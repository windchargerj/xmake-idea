package io.xmake.project.language

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.execution.ExecutionTargetListener
import com.intellij.execution.ExecutionTargetManager
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.ui.EditorNotifications
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.CatalogSnapshotTransitions
import io.xmake.lang.xmake.catalog.ProjectApiSnapshot
import io.xmake.lang.xmake.catalog.XMakeCatalogListener
import io.xmake.lang.xmake.catalog.XMakeCatalogListeners
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeEngineListener
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeEngineCapabilitiesFact
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog
import io.xmake.project.XMakeInfoChange
import io.xmake.project.XMakeInfoManager
import io.xmake.project.context.XMakeRuntimeContext
import io.xmake.project.context.contextWithoutToolkit
import io.xmake.project.context.runtimeContext
import io.xmake.project.profile.XMakeBuildProfileManager
import io.xmake.project.runWhenTrusted
import io.xmake.project.xmakeSettings
import io.xmake.run.command.ProfileCommands
import io.xmake.run.command.withProfileCommands
import io.xmake.run.target.xmakeProfileSelection
import io.xmake.utils.runLatestAfterCurrent
import io.xmake.utils.ui.coroutineScope
import io.xmake.utils.ui.uiEdt
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.annotations.TestOnly

/** Publishes only snapshots for the current execution environment. */
class XMakeRuntimeCatalogService(private val project: Project) : XMakeCatalogSource, XMakeCatalogRefreshControl, Disposable {
    private val stateLock = Any()
    private var latestGeneration = 0L

    @Volatile
    private var published = PublishedCatalogs()

    private val scope = coroutineScope(Dispatchers.IO)
    private val catalogListeners = XMakeCatalogListeners()
    private val refreshesAskedFor = AtomicInteger()
    private val dumpsRun = AtomicInteger()

    // Reserve the generation before debounce and before waiting for the command executor.
    private val refreshes = scope.runLatestAfterCurrent<Long>(REFRESH_DEBOUNCE) { generation ->
        if (canRefresh(generation)) {
            refreshCatalogs(generation)
            notifyProjectOnEdt {
                // A new request can arrive while this notification waits for the EDT.
                val current = synchronized(stateLock) {
                    generation == latestGeneration && published.refresh.generation == generation
                }
                if (current) project.messageBus.syncPublisher(XMakeCatalogRefreshed.TOPIC).catalogsRefreshed()
            }
        }
    }

    private val messageBusConnection = project.messageBus.connect(this)

    init {
        // The info manager forwards both directory edits and resolution updates, as well
        // as toolkit changes. It must be listening even before the startup activity runs.
        XMakeInfoManager.getInstance(project)
        messageBusConnection.subscribe(XMakeInfoManager.TOPIC, XMakeInfoManager.Listener(::cachesChanged))
        messageBusConnection.subscribe(ExecutionTargetManager.TOPIC, ExecutionTargetListener { selectionChanged() })
        messageBusConnection.subscribe(XMakeBuildProfileManager.TOPIC, XMakeBuildProfileManager.Listener(::selectionChanged))
        project.runWhenTrusted(this) { requestRefresh() }
    }

    override fun apiSnapshot(): ProjectApiSnapshot = published.apiSnapshot

    override fun policyCatalog(): CatalogSnapshot<XMakePolicyCatalog> = published.policies

    override fun addCatalogListener(listener: XMakeCatalogListener) = catalogListeners.add(listener)

    override fun removeCatalogListener(listener: XMakeCatalogListener) = catalogListeners.remove(listener)

    override fun lastRefreshResult(): String {
        val current = published
        return current.refresh.settingsSummary(current.apiSnapshot.environment)
    }

    override fun dispose() {
        synchronized(stateLock) { ++latestGeneration }
        messageBusConnection.disconnect()
        scope.cancel()
    }

    override fun requestRefresh() {
        if (project.isDisposed || !TrustedProjects.isProjectTrusted(project)) return
        synchronized(stateLock) {
            refreshes(++latestGeneration)
            refreshesAskedFor.incrementAndGet()
        }
    }

    private fun selectionChanged() {
        val selection = project.xmakeProfileSelection
        if (selection == published.context?.selection) {
            requestRefresh()
        } else {
            contextChanged()
        }
    }

    private fun contextChanged() {
        val previous: PublishedCatalogs
        val current: PublishedCatalogs
        synchronized(stateLock) {
            ++latestGeneration
            previous = published
            current = previous.withoutAnswer(null)
            published = current
        }
        requestRefresh()
        notifyChanges(previous, current)
    }

    private fun cachesChanged(change: XMakeInfoChange) {
        when (change) {
            XMakeInfoChange.PROJECT_DIRECTORY, XMakeInfoChange.TOOLKIT -> contextChanged()
            XMakeInfoChange.PROJECT_SCRIPT ->
                if (project.xmakeSettings.catalogRefreshTrigger.refreshesOn(change)) requestRefresh()
        }
    }

    @get:TestOnly
    internal val refreshesAskedForCount: Int
        get() = refreshesAskedFor.get()

    @get:TestOnly
    internal val dumpsRunCount: Int
        get() = dumpsRun.get()

    @get:TestOnly
    internal val refreshPending: Boolean
        get() = refreshes.isOutstanding

    private fun canRefresh(generation: Long): Boolean =
        !project.isDisposed && TrustedProjects.isProjectTrusted(project) &&
            synchronized(stateLock) { isUnrecorded(generation) }

    private suspend fun refreshCatalogs(generation: Long) {
        try {
            val selection = project.xmakeProfileSelection
            val profile = selection.profile
            val toolkit = profile?.resolveToolkit(project)
            if (profile == null || toolkit == null) {
                if (useContext(generation, project.contextWithoutToolkit(selection))) {
                    recordApiFailure(generation, XMakeCatalogRefreshFailureKind.NO_TOOLKIT_SELECTED)
                }
                return
            }
            if (!toolkit.isAvailable) {
                if (useContext(generation, null)) {
                    recordApiFailure(generation, XMakeCatalogRefreshFailureKind.PROCESS_CREATION)
                }
                return
            }
            project.withProfileCommands(profile, toolkit) {
                if (!canRefresh(generation)) return@withProfileCommands
                val mapper = remotePathMapper()
                if (!useContext(generation, environment.runtimeContext(selection, mapper))) return@withProfileCommands
                // The dump loads project Lua. Trust may have changed while another command ran.
                if (!canRefresh(generation)) return@withProfileCommands
                val result = exportApis()
                if (!canRefresh(generation)) return@withProfileCommands
                when (result) {
                    is XMakeCatalogDecodeResult.Success -> recordApiSuccess(generation, result.value.withLocalPaths(mapper))
                    is XMakeCatalogDecodeResult.Failure -> recordApiFailure(generation, result.kind)
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            // A failed command or mapping in the same generation keeps the last good answer.
            // Selection and directory changes have already withdrawn incompatible answers.
            if (canRefresh(generation)) recordApiFailure(generation, failureKindOf(error))
        }
    }

    private fun useContext(generation: Long, context: XMakeRuntimeContext?): Boolean {
        if (!canRefresh(generation)) return false
        val previous: PublishedCatalogs
        val current: PublishedCatalogs
        synchronized(stateLock) {
            if (!isUnrecorded(generation)) return false
            previous = published
            if (context != null && previous.context == context) return true
            current = previous.withoutAnswer(context)
            published = current
        }
        notifyChanges(previous, current)
        return true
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

    @TestOnly
    internal fun nextApiGeneration(): Long = synchronized(stateLock) { ++latestGeneration }

    internal fun recordApiSuccess(generation: Long, payload: XMakeApis): Boolean {
        val apiCatalog = payload.toApiCatalog()
        val policyCatalog = payload.policies?.toPolicyCatalog()
        val success = XMakeCatalogRefreshState.Success(generation, buildList { addAll(payload.errors) })
        return record(generation) { previous ->
            previous.copy(
                apis = CatalogSnapshotTransitions.ready(previous.apis, apiCatalog),
                policies = policyCatalog?.let { CatalogSnapshotTransitions.ready(previous.policies, it) }
                    ?: previous.policies.unavailable(),
                refresh = success,
            )
        }
    }

    internal fun recordApiFailure(generation: Long, kind: XMakeCatalogRefreshFailureKind): Boolean =
        record(generation) { previous ->
            previous.copy(refresh = XMakeCatalogRefreshState.Failure(generation, kind))
        }

    private inline fun record(generation: Long, update: (PublishedCatalogs) -> PublishedCatalogs): Boolean {
        val previous: PublishedCatalogs
        val current: PublishedCatalogs
        synchronized(stateLock) {
            if (!isUnrecorded(generation)) return false
            previous = published
            current = update(previous)
            published = current
        }
        return notifyChanges(previous, current)
    }

    private fun isUnrecorded(generation: Long): Boolean =
        generation == latestGeneration && published.refresh.generation != generation

    private fun notifyChanges(previous: PublishedCatalogs, current: PublishedCatalogs): Boolean {
        if (!scope.isActive || project.isDisposed) return false
        val catalogChanged = previous.apis !== current.apis || previous.policies !== current.policies ||
            previous.context != current.context
        val bannerChanged = previous.noXMake != current.noXMake
        if (!catalogChanged && !bannerChanged) return false

        // Subscribers to this source observe its publication immediately, even if another
        // source currently supplies the project's editors.
        if (catalogChanged) catalogListeners.tell()
        val engineChanged = previous.engine != current.engine
        notifyProjectOnEdt {
            // A following refresh result can change only the banner. It must not cancel
            // the invalidation for the context or engine that changed just before it.
            if (engineChanged) project.service<XMakeEngineListener>().luaEngineChanged()
            if (bannerChanged) EditorNotifications.getInstance(project).updateAllNotifications()
            if (catalogChanged) DaemonCodeAnalyzer.getInstance(project).restart("Xmake catalog changed")
        }
        return catalogChanged
    }

    private fun ownsProjectCatalog(): Boolean =
        scope.isActive && !project.isDisposed && project.serviceIfCreated<XMakeCatalogSource>() === this

    private fun notifyProjectOnEdt(notify: () -> Unit) {
        if (!ownsProjectCatalog()) return
        if (ApplicationManager.getApplication().isDispatchThread) {
            notify()
        } else {
            scope.launch(uiEdt) {
                if (ownsProjectCatalog()) notify()
            }
        }
    }

    override fun editorsShowNoXmake(): Boolean = published.noXMake

    private data class PublishedCatalogs(
        val context: XMakeRuntimeContext? = null,
        val apis: CatalogSnapshot<XMakeApiCatalog> = UNAVAILABLE,
        val policies: CatalogSnapshot<XMakePolicyCatalog> = UNAVAILABLE,
        val refresh: XMakeCatalogRefreshState = XMakeCatalogRefreshState.NeverAttempted,
    ) {
        val apiSnapshot = ProjectApiSnapshot(
            catalog = apis,
            allowHostFallback = context?.allowHostFallback == true,
            localProjectDirectory = context?.localProjectDirectory,
        )

        val engine: XMakeEngineCapabilitiesFact?
            get() = apiSnapshot.environment?.engine

        val noXMake: Boolean
            get() = refresh is XMakeCatalogRefreshState.Failure &&
                refresh.kind == XMakeCatalogRefreshFailureKind.NO_TOOLKIT_SELECTED

        fun withoutAnswer(context: XMakeRuntimeContext?) = PublishedCatalogs(
            context = context,
            apis = apis.unavailable(),
            policies = policies.unavailable(),
            refresh = refresh.onRuntimeChange(),
        )
    }

    companion object {
        private val Log = logger<XMakeRuntimeCatalogService>()
        private val UNAVAILABLE = CatalogSnapshot.Unavailable()
        private val REFRESH_DEBOUNCE = 300.milliseconds

        private fun CatalogSnapshot<*>.unavailable(): CatalogSnapshot.Unavailable = when (this) {
            is CatalogSnapshot.Unavailable -> this
            is CatalogSnapshot.Ready -> CatalogSnapshot.Unavailable(revision.next())
        }
    }
}
