package io.xmake.project.language

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.ui.EditorNotifications
import com.intellij.util.messages.Topic
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.CatalogSnapshotTransitions
import io.xmake.lang.xmake.catalog.XMakeCatalogListener
import io.xmake.lang.xmake.catalog.XMakeCatalogListeners
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeEngineListener
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeApiName
import io.xmake.lang.xmake.catalog.api.XMakeApiValueCheckFact
import io.xmake.lang.xmake.catalog.api.XMakeEngineCapabilitiesFact
import io.xmake.lang.xmake.catalog.api.XMakeInstallLayoutFact
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiFacts
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiRegistrationFact
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeEnvironment
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeParameterSignature
import io.xmake.lang.xmake.catalog.api.XMakeValueEnumerations
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog
import io.xmake.lang.xmake.catalog.policy.XMakePolicyDefaultToken
import io.xmake.lang.xmake.catalog.policy.XMakePolicyDefinition
import io.xmake.lang.xmake.catalog.policy.XMakePolicyName
import io.xmake.lang.xmake.catalog.policy.XMakePolicyValueSchema
import io.xmake.lang.xmake.catalog.policy.XMakeRuntimePolicyFacts
import io.xmake.project.XMakeCatalogRefreshTrigger
import io.xmake.project.XMakeInfoChange
import io.xmake.project.XMakeInfoManager
import io.xmake.project.profile.XMakeBuildProfileManager
import io.xmake.project.runWhenTrusted
import io.xmake.project.xmakeSettings
import io.xmake.run.command.ProfileCommands
import io.xmake.run.command.RemotePathMapper
import io.xmake.run.command.withProfileCommands
import io.xmake.run.target.activeOrSingleXMakeBuildProfile
import io.xmake.utils.publish
import io.xmake.utils.runLatestAfterCurrent
import io.xmake.utils.ui.coroutineScope
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import org.jetbrains.annotations.TestOnly

/** The lang-side authority for the runtime api and policy catalogs. It runs the bundled dump
 *  for the active profile through the shared command context, and projects the answer into
 *  read-only [CatalogSnapshot]s for completion. Changes arrive as the info manager's cache
 *  invalidation, which [XMakeCatalogRefreshTrigger] filters, and as build profile changes,
 *  which always count. */
class XMakeRuntimeCatalogService(private val project: Project) : XMakeCatalogSource, Disposable {

    private val catalogScope = coroutineScope()

    private val stateLock = Any()
    private var latestGeneration = 0L

    @Volatile
    private var published = PublishedCatalogs()

    /** Told once an answer is in place that differs from the one before. */
    private val catalogListeners = XMakeCatalogListeners()

    /** Whether the editors were last left with the banner of a missing xmake. */
    @Volatile
    private var editorsShowNoXMake = false

    private val refreshesAskedFor = AtomicInteger()
    private val dumpsRun = AtomicInteger()

    /** The refresh lane: a burst of requests answers once, after the quiet of [REFRESH_DEBOUNCE],
     *  and a request made while one answers is answered next. */
    private val refreshes = catalogScope.runLatestAfterCurrent<Unit>(REFRESH_DEBOUNCE) {
        if (!project.isDisposed) {
            refreshCatalogs()
            project.publish(XMakeCatalogRefreshed.TOPIC) { catalogsRefreshed() }
        }
    }

    /** Whether a read has already asked. The answer arrives after the debounce, so the attempt
     *  state still says `NeverAttempted` for as long as the refresh is pending; asking on that
     *  state alone queued one refresh per read until the first answer came. */
    private val firstReadAsked = AtomicBoolean()
    private val messageBusConnection = project.messageBus.connect(this)

    init {
        project.runWhenTrusted(this) { requestRefresh() }
        messageBusConnection.subscribe(
            XMakeInfoManager.TOPIC,
            XMakeInfoManager.Listener(::cachesChanged),
        )
        // The profile picks the xmake that answers and the options it answers with.
        messageBusConnection.subscribe(
            XMakeBuildProfileManager.TOPIC,
            XMakeBuildProfileManager.Listener { requestRefresh() },
        )
    }

    override fun apiCatalog(): CatalogSnapshot<XMakeApiCatalog> {
        ensureRefreshScheduled()
        return catalogForActiveToolkit()?.apis ?: UNAVAILABLE
    }

    override fun policyCatalog(): CatalogSnapshot<XMakePolicyCatalog> {
        ensureRefreshScheduled()
        return catalogForActiveToolkit()?.policies ?: UNAVAILABLE
    }

    override fun addCatalogListener(listener: XMakeCatalogListener) = catalogListeners.add(listener)

    override fun removeCatalogListener(listener: XMakeCatalogListener) = catalogListeners.remove(listener)

    override fun lastRefreshResult(): String {
        val answer = published
        val state = answer.refresh
        val servesAnAnswer = answer.apis is CatalogSnapshot.Ready && answer.belongsTo(activeToolkitId())
        return when (val attempt = state.latestAttempt) {
            XMakeCatalogLatestAttempt.NeverAttempted -> "Not refreshed yet."
            XMakeCatalogLatestAttempt.Success ->
                if (servesAnAnswer) {
                    toldSuccess(state.lastSuccess?.payload)
                } else {
                    "Waiting for the selected xmake to answer."
                }
            is XMakeCatalogLatestAttempt.Failure ->
                "Last refresh failed (${reasonOf(attempt.kind)}); " +
                    if (servesAnAnswer) "the previous answer is still in use." else "no API catalog until a refresh succeeds."
        }
    }

    /** xmake answers without loading the project's description when that fails to load; the
     *  scope kinds it then lists are its own, without the ones an `includes` of the project
     *  registers. */
    private fun toldSuccess(answer: XMakeApis?): String {
        val version = answer?.xmakeVersion?.let { ", $it" }.orEmpty()
        val notes = listOfNotNull(
            answer?.projectDescriptionLoaded?.takeIf { !it }?.let {
                "the project's description did not load, so the scope kinds are xmake's own"
            },
            answer?.errors?.takeIf { it.isNotEmpty() }?.let { "the xmake in use answered incompletely: ${it.joinToString("; ")}" },
        )
        return if (notes.isEmpty()) "Last refresh: OK$version." else "Last refresh: OK$version; " + notes.joinToString("; ") + "."
    }

    private fun catalogForActiveToolkit(): PublishedCatalogs? =
        published.takeIf { it.belongsTo(activeToolkitId()) }

    private fun activeToolkitId(): String? = project.activeOrSingleXMakeBuildProfile?.toolkitId

    override fun dispose() {
        messageBusConnection.disconnect()
    }

    override fun requestRefresh() {
        if (!project.isDisposed && TrustedProjects.isProjectTrusted(project)) {
            refreshes(Unit)
            refreshesAskedFor.incrementAndGet()
        }
    }

    private fun cachesChanged(change: XMakeInfoChange) {
        if (project.xmakeSettings.catalogRefreshTrigger.refreshesOn(change)) requestRefresh()
    }

    /** For tests: how often a refresh was asked for. */
    @get:TestOnly
    internal val refreshesAskedForCount: Int
        get() = refreshesAskedFor.get()

    /** For tests: how many dumps started; a refresh that stopped before one leaves it as is. */
    @get:TestOnly
    internal val dumpsRunCount: Int
        get() = dumpsRun.get()

    /** For tests: whether a refresh is waiting or running, so that a test can let xmake's
     *  answer be recorded before it records one of its own. */
    @get:TestOnly
    internal val refreshPending: Boolean
        get() = refreshes.isOutstanding

    /** The first read after project open schedules the refresh; later reads only serve
     *  the latest snapshot. */
    private fun ensureRefreshScheduled() {
        if (firstReadAsked.compareAndSet(false, true)) {
            requestRefresh()
        }
    }

    private suspend fun refreshCatalogs() {
        if (!TrustedProjects.isProjectTrusted(project)) return
        val profile = project.activeOrSingleXMakeBuildProfile ?: return recordNoProfileThatCanAnswer()
        profile.resolveToolkit(project) ?: return recordNoProfileThatCanAnswer()
        val generation = nextApiGeneration()
        try {
            project.withProfileCommands(profile) {
                // A queued dump can wait behind other commands. It loads the project's Lua code.
                if (TrustedProjects.isProjectTrusted(project)) refreshFromDump(generation, profile.toolkitId)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            // The dump records its own outcome inside exportApis; a failure around it, at
            // mapping the install layout or applying the answer, fails the attempt the same way.
            recordApiFailure(generation, failureKindOf(error))
        }
    }

    /** No profile names a toolkit that can answer: the attempt is recorded as the failure it
     *  was, so the next read serves the snapshot instead of asking again. Registering a toolkit
     *  or choosing one publishes a profile change, which asks. */
    private fun recordNoProfileThatCanAnswer() {
        recordApiFailure(nextApiGeneration(), XMakeCatalogRefreshFailureKind.NO_TOOLKIT_SELECTED)
    }

    /** Runs the bundled dump v2 exporter once. It is the one route for the APIs and the
     *  policies alike: the dual listing and registration fallback answered no engine, no
     *  install layout and no scope kinds on the versions that still offered it, and half a
     *  catalog is worse than none. */
    private suspend fun ProfileCommands.exportApis(): XMakeCatalogDecodeResult<XMakeApis> =
        try {
            dumpsRun.incrementAndGet()
            val payload = apiDumpOutput()
            val json = when (val parsed = XMakeApiDumpExporter.parseOutput(payload)) {
                is XMakeCatalogDecodeResult.Success -> parsed.value
                is XMakeCatalogDecodeResult.Failure -> {
                    Log.info("Dump v2 output parsing failed (${parsed.kind})")
                    return parsed
                }
            }
            when (val decoded = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(json)) {
                is XMakeCatalogDecodeResult.Failure -> {
                    Log.info("Dump v2 decode failed (${decoded.kind})")
                    decoded
                }

                is XMakeCatalogDecodeResult.Success -> {
                    Log.info(
                        "Dump v2 export succeeded: " +
                            "${decoded.value.signatures.size} signatures, " +
                            "total entries ${decoded.value.descriptionBuiltinApis.size + decoded.value.scriptInstanceApis.size}" +
                            (decoded.value.errors.takeIf { it.isNotEmpty() }?.let { "; sources failed: $it" } ?: ""),
                    )
                    decoded
                }
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Log.info("Dump v2 export failed (${error.message})")
            XMakeCatalogDecodeResult.Failure(failureKindOf(error))
        }

    private suspend fun ProfileCommands.refreshFromDump(generation: Long, installation: String?) {
        val changed = when (val result = exportApis()) {
            is XMakeCatalogDecodeResult.Success ->
                adoptApis(generation, result.value.withLocalPaths(remotePathMapper()), installation)

            is XMakeCatalogDecodeResult.Failure -> recordApiFailure(generation, result.kind)
        }
        if (changed && !project.isDisposed) {
            // Completion reads the snapshots lazily; the analyzer restart makes open
            // editors re-run their resolvers against the new vocabulary.
            DaemonCodeAnalyzer.getInstance(project).restart("Xmake catalog refreshed")
        }
    }

    /** Takes what xmake answered, for the APIs and the policies alike; true when a catalog
     *  changed. Files parse by what the engine compiles, so another answer than the last has
     *  them parse again. [installation] is the profile toolkit the answer belongs to; a catalog
     *  serves only while the profile names it. */
    internal fun adoptApis(generation: Long, payload: XMakeApis, installation: String? = null): Boolean {
        val engineBefore = engineOf(catalogForActiveToolkit()?.apis ?: UNAVAILABLE)
        val changed = recordApiSuccess(generation, payload, installation)
        if (changed && !project.isDisposed) {
            if (engineOf(catalogForActiveToolkit()?.apis ?: UNAVAILABLE) != engineBefore) {
                project.service<XMakeEngineListener>().luaEngineChanged()
            }
            catalogListeners.tell()
        }
        return changed
    }

    private fun engineOf(snapshot: CatalogSnapshot<XMakeApiCatalog>): XMakeEngineCapabilitiesFact? =
        (snapshot as? CatalogSnapshot.Ready)?.value?.environment?.engine

    internal fun nextApiGeneration(): Long = synchronized(stateLock) { ++latestGeneration }

    internal fun recordApiSuccess(
        generation: Long,
        payload: XMakeApis,
        installation: String? = null,
    ): Boolean = synchronized(stateLock) {
        if (!isUnrecorded(generation)) {
            return@synchronized false
        }
        val previous = published
        val answer = payload.snapshot()
        val apis = CatalogSnapshotTransitions.ready(previous.apis, answer.toApiCatalog())
        val policies = answer.policies?.let { CatalogSnapshotTransitions.ready(previous.policies, it.toPolicyCatalog()) }
            ?: when (val oldPolicies = previous.policies) {
                is CatalogSnapshot.Unavailable -> oldPolicies
                is CatalogSnapshot.Ready -> CatalogSnapshot.Unavailable(oldPolicies.revision.next())
            }
        published = PublishedCatalogs(
            toolkitId = installation,
            apis = apis,
            policies = policies,
            refresh = XMakeCatalogRefreshState(
                generation = generation,
                latestAttempt = XMakeCatalogLatestAttempt.Success,
                lastSuccess = XMakeCatalogRefreshSuccess(answer, generation),
            ),
        )
        installation != previous.toolkitId || apis != previous.apis || policies != previous.policies
    }.also { refreshEditorNotifications() }

    internal fun recordApiFailure(generation: Long, kind: XMakeCatalogRefreshFailureKind): Boolean =
        synchronized(stateLock) {
            if (!isUnrecorded(generation)) {
                return@synchronized false
            }
            published = published.copy(
                refresh = published.refresh.copy(
                    generation = generation,
                    latestAttempt = XMakeCatalogLatestAttempt.Failure(kind),
                ),
            )
            false
        }.also { refreshEditorNotifications() }

    /** The banner of an xmake.lua follows the latest attempt: it names the missing xmake while
     *  that failed for no build profile selecting one. The editors are told when that begins
     *  or ends, and only then. */
    private fun refreshEditorNotifications() {
        val noXMake = editorsShowNoXmake()
        if (noXMake == editorsShowNoXMake) return
        editorsShowNoXMake = noXMake
        ApplicationManager.getApplication().invokeLater({
            if (!project.isDisposed) EditorNotifications.getInstance(project).updateAllNotifications()
        }, ModalityState.any())
    }

    /** Whether [generation] is the latest attempt and recorded no outcome yet: the dump records
     *  its own inside [exportApis], and the handler of the refresh adds nothing once it did. */
    private fun isUnrecorded(generation: Long): Boolean =
        generation == latestGeneration && published.refresh.generation != generation

    private fun reasonOf(kind: XMakeCatalogRefreshFailureKind): String = when (kind) {
        XMakeCatalogRefreshFailureKind.NO_TOOLKIT_SELECTED -> "no build profile selects an xmake"
        XMakeCatalogRefreshFailureKind.PROCESS_CREATION -> "the xmake process could not start"
        XMakeCatalogRefreshFailureKind.PROCESS_OUTPUT -> "xmake gave no usable answer"
        XMakeCatalogRefreshFailureKind.NON_ZERO_EXIT -> "xmake exited with an error"
        XMakeCatalogRefreshFailureKind.VERSION_REFUSAL -> "the project requires a newer xmake"
        XMakeCatalogRefreshFailureKind.JSON_PARSE, XMakeCatalogRefreshFailureKind.SCHEMA ->
            "the answer of xmake could not be read"
    }

    override fun editorsShowNoXmake(): Boolean =
        published.refresh.latestAttempt ==
            XMakeCatalogLatestAttempt.Failure(XMakeCatalogRefreshFailureKind.NO_TOOLKIT_SELECTED)

    internal fun apiCatalogRefreshState(): XMakeCatalogRefreshState<XMakeApis> = published.refresh

    /** One published answer and the outcome of the latest attempt. A failure keeps the answer. */
    private data class PublishedCatalogs(
        val toolkitId: String? = null,
        val apis: CatalogSnapshot<XMakeApiCatalog> = UNAVAILABLE,
        val policies: CatalogSnapshot<XMakePolicyCatalog> = UNAVAILABLE,
        val refresh: XMakeCatalogRefreshState<XMakeApis> = XMakeCatalogRefreshState(),
    ) {
        fun belongsTo(activeToolkitId: String?): Boolean =
            toolkitId == null || toolkitId == activeToolkitId
    }

    companion object {
        private val Log = logger<XMakeRuntimeCatalogService>()

        private val UNAVAILABLE = CatalogSnapshot.Unavailable()
        private val REFRESH_DEBOUNCE = 300.milliseconds
    }
}

/** The catalog a decoded dump becomes; the tests build theirs the same way. */
internal fun XMakeApis.toApiCatalog(): XMakeApiCatalog =
    XMakeApiCatalog.from(
        XMakeRuntimeApiFacts(
            descriptionBuiltinApis = descriptionBuiltinApis.map(::XMakeApiName),
            descriptionBuiltinModuleApis = descriptionBuiltinModuleApis.map(::XMakeApiName),
            descriptionScopeApis = descriptionScopeApis.map(::XMakeApiName),
            scriptBuiltinApis = scriptBuiltinApis.map(::XMakeApiName),
            scriptBuiltinModuleApis = scriptBuiltinModuleApis.map(::XMakeApiName),
            scriptExtensionModuleApis = scriptExtensionModuleApis.map(::XMakeApiName),
            scriptCallableModuleApis = scriptCallableModuleApis.map(::XMakeApiName),
            scriptInstanceApis = scriptInstanceApis.map(::XMakeApiName),
            runtimeApiRegistrations = runtimeApiRegistrations.map { registration ->
                XMakeRuntimeApiRegistrationFact(
                    name = XMakeApiName(registration.name),
                    provider = registration.provider,
                    apiType = registration.apiType,
                )
            },
            rootApiRegistrations = rootApiRegistrations,
            sourcesOk = sourcesOk,
            valueEnumerations = XMakeValueEnumerations(
                platforms = platforms.map(::XMakeApiName),
                archs = archs.map(::XMakeApiName),
                modes = modes.map(::XMakeApiName),
                toolchains = toolchains.map(::XMakeApiName),
                tools = tools.map(::XMakeApiName),
                builtinRules = builtinRules.map(::XMakeApiName),
                runtimes = runtimes.map(::XMakeApiName),
                checks = apiValueChecks.map { check ->
                    XMakeApiValueCheckFact(
                        scope = check.scope,
                        api = check.api,
                        values = check.values.map(::XMakeApiName),
                        windowsClValues = check.windowsClValues.map(::XMakeApiName),
                    )
                },
            ),
            environment = toRuntimeEnvironment(),
            parameterSignatures = signatures.mapValues { (_, signature) ->
                XMakeRuntimeParameterSignature(
                    parameterCount = signature.nparams,
                    names = signature.params,
                    takesTheRest = signature.isVararg,
                )
            },
        ),
    )

private fun XMakeApis.toRuntimeEnvironment(): XMakeRuntimeEnvironment = XMakeRuntimeEnvironment(
    xmakeVersion = xmakeVersion,
    engine = engineCapabilities?.let { engine ->
        XMakeEngineCapabilitiesFact(
            integerDivision = engine.integerDivision,
            bitwise = engine.bitwise,
            gotoAndLabels = engine.gotoAndLabels,
            attributes = engine.attributes,
            globalDeclarations = engine.globalDeclarations,
            namedVararg = engine.namedVararg,
            globalAsName = engine.globalAsName,
        )
    },
    installation = installLayout?.let { layout ->
        XMakeInstallLayoutFact(
            programDirectory = layout.programDirectory,
            programFile = layout.programFile,
            globalDirectory = layout.globalDirectory,
            builtinIncludesDirectory = layout.builtinIncludesDirectory,
            moduleDirectories = layout.moduleDirectories,
        )
    },
    projectScopeKinds = projectScopeKinds,
    projectDescriptionLoaded = projectDescriptionLoaded,
    descriptionFiles = descriptionFiles,
)

private fun XMakePolicies.toPolicyCatalog(): XMakePolicyCatalog =
    XMakePolicyCatalog.from(
        XMakeRuntimePolicyFacts(
            map { policy ->
                XMakePolicyDefinition(
                    name = XMakePolicyName(policy.name),
                    description = policy.description,
                    valueSchema = policy.defaultValue?.let { defaultValue ->
                        XMakePolicyValueSchema.Partial(XMakePolicyDefaultToken(defaultValue.toString()))
                    } ?: XMakePolicyValueSchema.Unknown,
                )
            },
        ),
    )

/** The answer with the paths the build host spells rewritten for this machine, the ones of
 *  the installation and the ones of the description files alike. A description file this
 *  machine cannot place is left out. */
internal fun XMakeApis.withLocalPaths(mapper: RemotePathMapper): XMakeApis = copy(
    installLayout = installLayout?.toLocal(mapper),
    descriptionFiles = descriptionFiles.mapNotNull { mapToLocalPath(it, mapper) },
)

internal fun XMakeInstallLayout.toLocal(mapper: RemotePathMapper): XMakeInstallLayout =
    XMakeInstallLayout(
        programDirectory = mapToLocalPath(programDirectory, mapper).orEmpty(),
        programFile = mapToLocalPath(programFile, mapper).orEmpty(),
        globalDirectory = mapToLocalPath(globalDirectory, mapper).orEmpty(),
        builtinIncludesDirectory = mapToLocalPath(builtinIncludesDirectory, mapper).orEmpty(),
        moduleDirectories = moduleDirectories.mapNotNull { mapToLocalPath(it, mapper) },
    )

private fun mapToLocalPath(rawPath: String, mapper: RemotePathMapper): String? {
    if (rawPath.isBlank()) return null
    val path = try {
        Path.of(rawPath)
    } catch (_: InvalidPathException) {
        return null
    }
    return mapper.toLocal(path)?.toString()?.takeIf { it.isNotBlank() }
}
