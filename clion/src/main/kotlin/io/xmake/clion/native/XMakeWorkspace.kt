/*!A Xmake integration in IntelliJ IDEA/Clion
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Copyright (C) 2015-present, Xmake Open Source Community.
 *
 * @file        XMakeWorkspace.kt
 *
 */

package io.xmake.clion.native

import com.intellij.execution.ExecutionTargetListener
import com.intellij.execution.ExecutionTargetManager
import com.intellij.ide.util.PropertiesComponent
import com.intellij.notification.NotificationType
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.StoragePathMacros
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.util.Alarm
import com.jetbrains.cidr.cpp.toolchains.CPPEnvironment
import com.jetbrains.cidr.cpp.toolchains.CPPToolSet
import com.jetbrains.cidr.cpp.toolchains.CPPToolchains
import com.jetbrains.cidr.lang.CLanguageKind
import com.jetbrains.cidr.lang.OCLanguageKind
import com.jetbrains.cidr.lang.toolchains.CidrToolEnvironment
import com.jetbrains.cidr.lang.workspace.OCResolveConfiguration
import com.jetbrains.cidr.lang.workspace.OCVariant
import com.jetbrains.cidr.lang.workspace.OCWorkspace
import com.jetbrains.cidr.lang.toolchains.CidrCompilerSwitches
import com.jetbrains.cidr.lang.workspace.compiler.OCCompilerKind
import com.jetbrains.cidr.lang.workspace.compiler.resolver.OCCompilerResolver
import com.jetbrains.cidr.project.workspace.CidrWorkspace
import com.jetbrains.cidr.project.workspace.OCRootsSynchronizer
import io.xmake.clion.compdb.XMakeArmccCompilerKind
import io.xmake.clion.compdb.XMakeCompilerResolver
import io.xmake.project.profile.XMakeBuildProfileManager
import io.xmake.run.command.RemotePathMapper
import io.xmake.run.command.XMakeModel
import io.xmake.run.command.XMakeModelToolchain
import io.xmake.run.command.XMakeModelTarget
import io.xmake.run.command.parseXMakeModel
import io.xmake.utils.path.drvfsToWindows
import io.xmake.run.command.generateProjectModel
import io.xmake.run.command.refreshProjectModel
import io.xmake.project.directory.XMakeBuildDirectoryExclusions
import io.xmake.project.directory.XMakeProjectDirectoryManager
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.project.toolkit.sshConfigOrNull
import io.xmake.project.toolkit.wslDistributionOrNull
import io.xmake.run.command.compileCommandsFile
import io.xmake.run.command.projectModelToolkit
import io.xmake.utils.notify
import org.jdom.Element
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.locks.ReentrantLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

private val Log = logger<XMakeWorkspace>()

/** What a reload regenerates: a configure pass and the export, or the export alone. */
private enum class ReloadKind { WithConfigure, SourcesOnly }

/** Whether the project has a linked native XMake workspace right now; the platform
 *  workspace state is the only source of this. */
internal val Project.hasLinkedWorkspace: Boolean
    get() = serviceIfCreated<XMakeWorkspace>()?.isLinked == true

/**
 * The native XMake workspace, in the direct-commit shape: the model produced by the
 * bundled model.lua exporter is committed straight into the platform's OCWorkspace
 * through its modifiable model (the path the Bazel plugin uses), because the CLion
 * external-system framework module is internal to the jetbrains namespace in 2026.2
 * and cannot be depended on by a third-party plugin.
 *
 * The compiler kind of every source batch still resolves through the platform chain,
 * so the kinds this plugin claims (armcc, armclang, SDCC) keep their dialect handling.
 */
@Service(Service.Level.PROJECT)
@State(
    name = "io.xmake.clion.native.XMakeWorkspace",
    storages = [Storage(StoragePathMacros.WORKSPACE_FILE)],
)
class XMakeWorkspace(project: Project) :
    CidrWorkspace(project),
    PersistentStateComponent<Element> {

    /** Contribute the resolve configurations as workspace-model entities. Without this
     *  the commit only updates the in-memory OCWorkspace (`CidrWorkspace` returns false
     *  by default) and CLion's project model — and therefore code insight — sees no
     *  sources at all. The bundled external-system workspaces all enable it. */
    override val isOCResolveConfigurationEntityEnabled: Boolean = true

    /** Whether the native workspace ever linked for this project: once true, the
     *  compilation database auto-link stays off; the user controls the fallback. */
    @Volatile
    private var everLinked = false

    /** Whether the native workspace ever linked for this project. */
    fun hasEverLinkedNativeModel(): Boolean = everLinked

    /** The configuration ids this model committed, refreshed on every commit and
     *  restored from the persisted state, so a target renamed between two sessions
     *  does not leave a stale configuration behind. */
    @Volatile
    private var knownConfigIds: Set<String> = emptySet()

    /** The environment of the last commit per target: the debugger reuses the one of
     *  the target being debugged, so its probes and tools resolve exactly what that
     *  target's toolchain provides. */
    private val lastEnvironments =
        java.util.concurrent.ConcurrentHashMap<String, com.jetbrains.cidr.cpp.toolchains.CPPEnvironment>()

    /** The environment of the last commit, whichever target filled it; the fallback
     *  when the debugged target has none. */
    @Volatile
    private var lastEnvironment: com.jetbrains.cidr.cpp.toolchains.CPPEnvironment? = null

    /** The targets of the last committed model (name -> kind), refreshed on every
     *  commit, so run-configuration checks can reject an unknown target without
     *  touching the disk on the EDT. Empty when the workspace is unlinked. */
    @Volatile
    private var committedTargets: Map<String, String> = emptyMap()

    /** The target names of the last committed model; empty when unlinked. */
    fun committedTargetNames(): Set<String> = committedTargets.keys

    /** The environment for the debugger, or null before the first commit. */
    fun debuggerEnvironment(targetName: String?): com.jetbrains.cidr.cpp.toolchains.CPPEnvironment? =
        targetName?.let { lastEnvironments[it] } ?: lastEnvironment

    /** The directory this workspace is linked to, or null when unlinked; the entry
     *  points use it to keep an already-linked root from re-linking itself. */
    fun linkedProjectDirectory(): java.nio.file.Path? = projectPathOrNull

    /** Serializes reloads: a change that arrives during one reload waits for the
     *  next one instead of committing two models concurrently. */
    private val reloadLock = ReentrantLock()

    @Volatile
    private var reloadQueued = false

    /** The last failure already shown to the user, so an unchanged failure does not
     *  produce a balloon on every reload. */
    @Volatile
    private var lastReloadFailure: String? = null

    /** The source files of the last committed model, normalized with '/'. A content
     *  change to a source the model does not know yet is a file that xmake's glob has
     *  not collected — the VFS coalesces a create followed by its first write into a
     *  single content event, so the event type alone cannot tell them apart. */
    @Volatile
    private var knownSourcePaths: Set<String> = emptySet()

    /** A create and its first write can arrive as two events around a reload; a
     *  duplicate source-set trigger for the same path inside this window would run a
     *  second configure pass for the same change. */
    @Volatile
    private var lastSourceEventPath: String? = null

    @Volatile
    private var lastSourceEventAt: Long = 0

    /** Debounces the automatic reload: one save can produce several VFS events, and a
     *  configure pass is expensive. The alarm runs on a pooled thread, where the
     *  model generation already belongs. */
    private val autoReloadAlarm = Alarm(Alarm.ThreadToUse.POOLED_THREAD, project)

    init {
        refreshExcludedSourcePrefixes()
        val connection = project.messageBus.connect(project)
        connection.subscribe(
            ExecutionTargetManager.TOPIC,
            ExecutionTargetListener { scheduleAutoReload("the execution target changed") },
        )
        connection.subscribe(
            XMakeBuildProfileManager.TOPIC,
            XMakeBuildProfileManager.Listener {
                refreshExcludedSourcePrefixes()
                scheduleAutoReload("the build profile changed")
            },
        )
        // The configured project directory is the workspace's content root: moving it
        // must re-link the workspace and regenerate the model against the new directory.
        connection.subscribe(
            XMakeProjectDirectoryManager.TOPIC,
            XMakeProjectDirectoryManager.Listener {
                refreshExcludedSourcePrefixes()
                scheduleAutoReload("the project directory changed")
            },
        )
        // The compilation-commands path refreshes on the same signal; the native model
        // must describe the file that is about to be built, not the one from the link.
        VirtualFileManager.getInstance().addAsyncFileListener({ events ->
            if (events.any(::isXMakeLuaEvent)) {
                scheduleAutoReload("xmake.lua changed")
            } else if (events.any(::isSourceSetEvent)) {
                // A source-only change needs no configure: every xmake process re-reads
                // the project script and re-globs the files, so the exporter sees the
                // change on its own and the reload skips that pass entirely.
                scheduleSourceSetReload()
            }
            null
        }, project)
    }

    /** Regenerates and commits the model after the project's build description changed.
     *  Only linked projects reload: an unlinked workspace has no model to refresh. */
    private fun scheduleAutoReload(reason: String) = scheduleReload(reason, ReloadKind.WithConfigure)

    private fun scheduleSourceSetReload() =
        scheduleReload("a source file was added or removed", ReloadKind.SourcesOnly)

    /** A source-only event waiting to reload must not downgrade a project-script
     *  change that scheduled before it, so the two levels merge here. */
    @Volatile
    private var pendingKind: ReloadKind? = null

    private fun scheduleReload(reason: String, kind: ReloadKind) {
        if (!isLinked || project.isDisposed) return
        pendingKind = when (kind) {
            ReloadKind.WithConfigure -> ReloadKind.WithConfigure
            ReloadKind.SourcesOnly -> pendingKind ?: ReloadKind.SourcesOnly
        }
        Log.info("Scheduling an XMake model reload: $reason" + if (kind == ReloadKind.WithConfigure) "" else " (no configure)")
        autoReloadAlarm.cancelAllRequests()
        autoReloadAlarm.addRequest({
            val kindNow = pendingKind
            pendingKind = null
            if (kindNow == null || !isLinked || project.isDisposed) return@addRequest
            runCatching { runAutoReload(kindNow) }
                .onFailure { notifyReloadFailure("The automatic XMake model reload failed", it) }
        }, AUTO_RELOAD_DELAY_MS)
    }

    /** Runs one automatic reload; a request that arrives while another reload is in
     *  flight is coalesced into a single follow-up run. */
    private fun runAutoReload(kind: ReloadKind) {
        if (!reloadLock.tryLock()) {
            reloadQueued = true
            pendingKind = when (kind) {
                ReloadKind.WithConfigure -> ReloadKind.WithConfigure
                ReloadKind.SourcesOnly -> pendingKind ?: ReloadKind.SourcesOnly
            }
            return
        }
        try {
            reloadModel(kind)
        } finally {
            reloadLock.unlock()
            if (reloadQueued) {
                reloadQueued = false
                scheduleAutoReload("a change arrived during the reload")
            }
        }
    }

    /** A manual link or a project-open reload waits for an automatic one to finish. */
    private fun runReloadBlocking(kind: ReloadKind = ReloadKind.WithConfigure) {
        reloadLock.lock()
        try {
            reloadModel(kind)
        } finally {
            reloadLock.unlock()
            // An automatic reload that arrived while this blocking run held the lock
            // could not run; schedule its coalesced follow-up now.
            if (reloadQueued) {
                reloadQueued = false
                scheduleAutoReload("a change arrived during the reload")
            }
        }
    }

    private fun isXMakeLuaEvent(event: VFileEvent): Boolean =
        event.file?.name?.equals(XMAKE_LUA_FILE_NAME, ignoreCase = true) == true

    /** A source set change can alter what xmake's globs collect. A content edit alone
     *  cannot, but the VFS coalesces "create then write" into one content event, so a
     *  source the last model does not contain is treated as an addition either way. */
    private fun isSourceSetEvent(event: VFileEvent): Boolean {
        val path = projectSourcePath(event) ?: return false
        if (event is VFileContentChangeEvent && path in knownSourcePaths) return false
        val now = System.currentTimeMillis()
        if (path == lastSourceEventPath && now - lastSourceEventAt < SOURCE_EVENT_DEDUPE_MS) {
            return false
        }
        lastSourceEventPath = path
        lastSourceEventAt = now
        return true
    }

    /** The normalized path of a project source file carried by [event], or null. */
    private fun projectSourcePath(event: VFileEvent): String? {
        val path = sourceEventPath(event)?.replace(File.separatorChar, '/') ?: run {
            // Create events can carry the child only by name before a refresh applies
            // it; logging keeps a swallowed source-set change diagnosable.
            if (event is com.intellij.openapi.vfs.newvfs.events.VFileCreateEvent) {
                Log.info("A source create event carried no resolvable path: " + event.path)
            }
            return null
        }
        val extension = path.substringAfterLast('.', "").lowercase()
        if (extension !in SOURCE_EXTENSIONS) return null
        // A linked project directory may live outside the IDE project root (a
        // monorepo sibling); both roots describe sources of this workspace.
        val roots = buildList {
            project.basePath?.let { add(it.replace(File.separatorChar, '/')) }
            projectPathOrNull?.toString()?.let { add(it.replace(File.separatorChar, '/')) }
        }.distinct()
        val relative = roots.firstNotNullOfOrNull { root ->
            path.takeIf { it.startsWith("$root/") }?.removePrefix("$root/")
        } ?: return null
        if (relative.split('/').any { it in EXCLUDED_DIRECTORIES }) return null
        // A profile can send its build output to a custom directory; sources appearing
        // there are generated artifacts, not the user's inputs.
        if (excludedSourcePrefixes.any { path.startsWith("$it/") }) return null
        return path
    }

    /** The path a source-set event names, whether or not the platform has resolved the
     *  file into the VFS yet. */
    private fun sourceEventPath(event: VFileEvent): String? {
        event.file?.let { return it.path }
        val create = event as? com.intellij.openapi.vfs.newvfs.events.VFileCreateEvent ?: return null
        val parent = create.parent ?: return null
        return parent.path + "/" + create.childName
    }

    /** The profile build directories in local spelling; a source event under one of
     *  them is generated output. Refreshed when the profiles or the project directory
     *  change, because the VFS listener thread must not resolve settings itself. */
    @Volatile
    private var excludedSourcePrefixes: Set<String> = emptySet()

    private fun refreshExcludedSourcePrefixes() {
        excludedSourcePrefixes = XMakeBuildDirectoryExclusions.buildDirectoryUrls(project)
            .mapNotNull { url ->
                runCatching { VfsUtil.urlToPath(url).replace(File.separatorChar, '/').trimEnd('/') }.getOrNull()
            }.toSet()
    }

    /** The compiler kind of [executable] through the platform resolver chain, so this
     *  plugin's claimed kinds behave exactly like in the compilation database flow.
     *  The environment comes from the model itself, so no CLion toolchain is needed for
     *  the resolve model to be correct. */
    private fun compilerKindOf(executable: String?, environment: CidrToolEnvironment?): OCCompilerKind? {
        if (executable == null) return null
        val hostType = project.projectModelToolkit()?.host?.type
        if (hostType == null || hostType == ToolkitHostType.LOCAL) {
            if (environment != null) {
                runCatching { OCCompilerResolver.resolve(project, Path.of(executable), environment) }
                    .onFailure { Log.warn("Could not resolve the compiler kind of $executable", it) }
                    .getOrNull()
                    ?.let { return it }
            }
        }
        // A remote compiler is not reachable from here: the platform chain needs a
        // local file, but this plugin's claimed kinds are recognized by name — and
        // their probe runs on the build host, so the claim still applies.
        if (environment != null) {
            XMakeCompilerResolver().resolveOrNull(project, Path.of(executable), environment)
                ?.let { return it }
        }
        return builtInKindByName(executable.substringAfterLast('/').substringAfterLast('\\'))
    }

    /** The platform's built-in compiler kind for a well-known executable name. */
    private fun builtInKindByName(executableName: String): OCCompilerKind? =
        when (executableName.lowercase().removeSuffix(".exe")) {
            "gcc", "g++", "cc", "c++" -> com.jetbrains.cidr.lang.workspace.compiler.GCCCompilerKind
            "clang", "clang++" -> com.jetbrains.cidr.lang.workspace.compiler.ClangCompilerKind
            "clang-cl" -> com.jetbrains.cidr.lang.workspace.compiler.ClangClCompilerKind
            "cl" -> com.jetbrains.cidr.lang.workspace.compiler.MSVCCompilerKind
            else -> null
        }

    /** Links [root] (the directory with xmake.lua), then generates and commits the model. */
    fun linkAndReload(root: Path) {
        // The commands and the model must run in the linked directory, not in a
        // previously configured one: a monorepo can link a nested xmake project.
        alignConfiguredProjectDirectory(root)
        linkWithProject(root, true)
        // Linking after an unlink must bring the workspace back: initializeAndStart is
        // the same gate load() uses, without triggering a second model reload here.
        runCatching { initializeAndStart() }
            .onFailure { Log.warn("Could not initialize the XMake workspace", it) }
        everLinked = true
        runReloadBlocking()
        detachCompilationDatabase("the native XMake model took over")
        warnAboutCoexistingCompilationDatabase()
    }

    /** Regenerates and commits the model on demand; a no-op with a hint when the
     *  workspace is not linked. */
    fun reloadNow() {
        if (!isLinked) {
            project.notify(
                "XMake project model",
                "The native XMake workspace is not linked. Use " +
                    "<b>Tools | Link XMake Project (Native Model)</b> first.",
                NotificationType.WARNING,
            )
            return
        }
        runReloadBlocking()
    }

    /** Detaches the native workspace. The resolve model, the stored configuration ids and
     *  the link state are dropped. The compilation database workspace is detached as
     *  well: it is a second Cidr workspace and, as long as it stays initialized, CMake's
     *  own Load action stays disabled even though the XMake model is gone. */
    fun unlinkProject() {
        if (!isLinked && knownConfigIds.isEmpty()) {
            project.notify(
                "XMake project model",
                "The native XMake workspace is not linked.",
                NotificationType.WARNING,
            )
            return
        }
        autoReloadAlarm.cancelAllRequests()
        // A reload in flight would commit its model right back over the detach.
        reloadLock.lock()
        try {
            val root = projectPathOrNull
            val workspace = OCWorkspace.getInstance(project)
            val modifiable = workspace.getModifiableModel(CLIENT_KEY)
            try {
                modifiable.setClientVersion(1)
                // A client key can hold configurations of several clients (the "Legacy"
                // key is the merge point), so remove a snapshot, not a live view.
                for (config in modifiable.configurations.toList()) {
                    if (config.uniqueId.startsWith(CONFIG_ID_PREFIX)) {
                        runCatching { modifiable.removeConfiguration(config) }
                            .onFailure { Log.warn("Could not remove ${config.uniqueId}", it) }
                    }
                }
                modifiable.preCommit()
                runBlocking { modifiable.commitAndContribute() }
            } finally {
                modifiable.dispose()
            }
            unlink()
            // The platform keeps the content root across unlink(); clearing it keeps our
            // module roots from surviving the detach.
            runCatching { setContentRoot(root, null) }
                .onFailure { Log.warn("Could not clear the XMake content root", it) }
            // An initialized workspace keeps CMake's own Load action disabled; leave the
            // project to CMake once the user detaches the native model.
            runCatching { unload(true) }
                .onFailure { Log.warn("Could not unload the XMake workspace", it) }
            knownConfigIds = emptySet()
            knownSourcePaths = emptySet()
            lastEnvironments.clear()
            lastEnvironment = null
            committedTargets = emptyMap()
        } finally {
            reloadLock.unlock()
        }
        detachCompilationDatabase("the native XMake model was unlinked")
        syncContentRoots("Could not sync the workspace content roots after the unlink")
        Log.info(
            "The native XMake workspace was unlinked; initialized workspaces: " +
                CidrWorkspace.getInitializedWorkspaces(project)
                    .map { it.javaClass.simpleName } +
                ", resolve configurations: " +
                OCWorkspace.getInstance(project).configurations.size,
        )
        project.notify(
            "XMake project model",
            "The native XMake workspace was unlinked. CMake can load the project again, " +
                "or link the XMake model from the Tools menu when you need it back.",
            NotificationType.INFORMATION,
        )
    }

    /** Detaches the compilation database workspace. Removing the settings alone is not
     *  enough: `.idea/misc.xml` persists the workspace's own project directory, so it is
     *  linked again on every project open and keeps CMake's Load action disabled. The
     *  resolve configurations it committed are dropped, the workspace is unloaded and
     *  its persisted state is cleared. */
    private fun detachCompilationDatabase(reason: String): Boolean {
        val workspace = runCatching {
            com.jetbrains.cidr.cpp.compdb.CompDBWorkspace.getInstance(project)
        }.getOrNull() ?: return false
        var detached = false
        var announced = false
        val settings = runCatching {
            com.jetbrains.cidr.cpp.compdb.settings.CompDBSettings.getInstance(project)
        }.getOrNull()
        val linked = runCatching {
            com.jetbrains.cidr.cpp.compdb.CompDBUtil.linkedProjectSettings(project)
        }.getOrNull().orEmpty()
        for (entry in linked) {
            val path = entry.externalProjectPath ?: continue
            val unlinked = runCatching { settings?.unlinkExternalProject(path) }.getOrNull() == true
            if (unlinked) {
                Log.info("Unlinked the compilation database project: $path")
                announced = true
            } else {
                Log.warn("Could not unlink the compilation database project: $path")
            }
        }
        val clientKey = runCatching { workspace.clientKey }.getOrNull()
        if (clientKey != null) {
            val configurations = runCatching {
                OCWorkspace.getInstance(project).getConfigurations(clientKey)
            }.getOrDefault(emptyList())
            if (configurations.isNotEmpty()) {
                removeClientConfigurations(clientKey)
                detached = true
            }
        }
        if (workspace.isLinked || workspace.wasLinkedBefore()) {
            runCatching { workspace.unload(true) }
                .onFailure { Log.warn("Could not unload the compilation database workspace", it) }
            // Clear the state the workspace would otherwise persist into .idea/misc.xml.
            runCatching { workspace.loadState(CidrWorkspace.State(null, null).createElement()) }
                .onFailure {
                    Log.warn("Could not clear the compilation database workspace state", it)
                }
            // The database workspace contributes roots as well as configurations.
            runCatching {
                com.intellij.openapi.application.ApplicationManager.getApplication().invokeAndWait {
                    com.intellij.openapi.application.ApplicationManager.getApplication().runWriteAction {
                        runCatching {
                            OCRootsSynchronizer.getInstance(project).updateRootsBlocking(
                                mapOf<CidrWorkspace, File?>(workspace to null),
                            )
                        }.onFailure {
                            Log.warn("Could not drop the compilation database roots", it)
                        }
                    }
                }
            }
            detached = true
        }
        if (detached) {
            Log.info("Detached the compilation database workspace ($reason)")
        }
        if (announced) {
            project.notify(
                "Compilation database was unlinked",
                "The linked compilation database project was removed from the IDE because " +
                    "the native XMake workspace owns the resolve model. The " +
                    "<code>compile_commands.json</code> file itself was not deleted.",
                NotificationType.INFORMATION,
            )
        }
        return detached
    }

    /** Removes every resolve configuration committed under [clientKey] and contributes
     *  the change, so the files of that model lose their project-source marks. */
    private fun removeClientConfigurations(clientKey: String) {
        val workspace = OCWorkspace.getInstance(project)
        val modifiable = workspace.getModifiableModel(clientKey)
        try {
            modifiable.setClientVersion(1)
            for (config in modifiable.configurations.toList()) {
                runCatching { modifiable.removeConfiguration(config) }
                    .onFailure { Log.warn("Could not remove ${config.uniqueId}", it) }
            }
            modifiable.preCommit()
            runBlocking { modifiable.commitAndContribute() }
        } catch (error: Throwable) {
            Log.warn("Could not remove the resolve configurations of $clientKey", error)
        } finally {
            modifiable.dispose()
        }
    }

    /** Makes [root] the configured local project directory, keeping the per-host
     *  directories untouched (they name the same project on their own hosts). */
    private fun alignConfiguredProjectDirectory(root: Path) {
        val directories = project.xmakeProjectDirectories
        val state = directories.state
        val localRoot = root.toString()
        if (state.localDirectory != localRoot) {
            directories.replaceState(state.copy(localDirectory = localRoot))
            // The link itself is about to run the reload that this change requests.
            autoReloadAlarm.cancelAllRequests()
        }
    }

    /** One balloon when a compilation database sits next to the native model: CLion
     *  may keep using that database's configuration for a file listed by both, and the
     *  native switches would never reach the parser. */
    private fun warnAboutCoexistingCompilationDatabase() {
        val database = runCatching {
            compileCommandsFile(project)?.takeIf { Files.isRegularFile(it) }
        }.getOrNull() ?: return
        Log.warn("A compilation database is present next to the native XMake workspace: $database")
        val warnedKey = "io.xmake.native.warnedCompilationDatabase"
        val properties = PropertiesComponent.getInstance(project)
        if (properties.getValue(warnedKey) == database.toString()) return
        properties.setValue(warnedKey, database.toString())
        project.notify(
            "Two C/C++ project models are active",
            "This project has both a compilation database (<b>" +
                StringUtil.escapeXmlEntities(database.toString()) + "</b>) and the native XMake " +
                "workspace linked. For a file listed by both, the IDE may use the compilation " +
                "database's configuration, so the native switches (toolchain, special compilers, " +
                "inline-assembly dialect) may not apply. Unlink or delete the compilation database " +
                "to use the native model alone.",
            NotificationType.WARNING,
        )
    }

    /** Keeps the link and the workspace content root on the configured project
     *  directory. The settings page can move that directory after linking, and the
     *  platform's own `linkWithProject` deliberately preserves an existing content
     *  root, so the move has to be applied explicitly. */
    private fun alignLinkedProjectDirectory() {
        if (!isLinked) return
        val localRoot = runCatching {
            Path.of(project.xmakeProjectDirectories.resolveLocalSyncDirectory())
        }.getOrElse { error ->
            Log.warn("Could not resolve the XMake local project directory", error)
            return
        }
        if (!Files.isDirectory(localRoot)) {
            Log.warn("The XMake project directory does not exist locally: $localRoot")
            return
        }
        val normalized = localRoot.normalize()
        val linked = projectPathOrNull?.normalize()
        // A null content root is how the platform spells "the project directory
        // itself"; it is not a missing root.
        val contentRootPath = contentRoot?.toPath()?.normalize() ?: linked
        if (linked == normalized && contentRootPath == normalized) return

        Log.info("Moving the XMake workspace to $normalized")
        linkWithProject(localRoot)
        val contentRootFile = LocalFileSystem.getInstance()
            .refreshAndFindFileByNioFile(localRoot)
        if (contentRootFile == null) {
            Log.warn("The new XMake content root is not in the VFS: $localRoot")
            return
        }
        runCatching { runBlocking { changeContentRoot(contentRootFile) } }
            .onFailure { Log.warn("Could not move the XMake workspace content root", it) }
    }

    /** One reload: generate the model, commit it into OCWorkspace, sync the roots.
     *  Runs on a pooled thread (the link action posts it as a backgroundable task). */
    private fun reloadModel(kind: ReloadKind) {
        alignLinkedProjectDirectory()
        Log.info("Generating the XMake project model" + if (kind == ReloadKind.WithConfigure) "" else " (no configure)")
        val generated = runCatching {
            runBlocking {
                withContext(Dispatchers.IO) {
                    when (kind) {
                        ReloadKind.WithConfigure -> project.generateProjectModel()
                        ReloadKind.SourcesOnly -> project.refreshProjectModel()
                    }
                }
            }
        }.getOrElse { error ->
            notifyReloadFailure("The XMake project model could not be generated", error)
            return
        }
        val model = generated?.let { path ->
            runCatching { parseXMakeModel(path) }.getOrElse { error ->
                notifyReloadFailure("The XMake project model could not be parsed", error)
                return
            }
        }
        if (model == null) {
            notifyReloadFailure("The XMake project model was empty or unreadable")
            return
        }
        Log.info("Committing the XMake model: ${model.targets.size} targets")
        // The roots synchronizer owns the bridge module that the workspace-model entity
        // attaches to; sync once before the commit so the entity has a host.
        syncContentRoots("Could not sync the workspace roots before the commit")
        Log.info("Bridge module before commit: " + (module?.name ?: "<none>"))
        val commitFailure = runCatching { commitModel(model) }.exceptionOrNull()
        if (commitFailure != null) {
            notifyReloadFailure("The XMake model could not be committed", commitFailure)
        } else {
            lastReloadFailure = null
        }
        Log.info("Syncing the workspace content roots")
        syncContentRoots("Could not sync the workspace content roots")
        Log.info("The XMake workspace reload finished")
    }

    /** Reports one reload failure per distinct reason; the workspace keeps its last
     *  good model, so the user needs to know the editor is looking at stale data. */
    private fun notifyReloadFailure(message: String, error: Throwable? = null) {
        val detail = error?.message?.take(300).orEmpty()
        val key = message + "|" + detail
        if (lastReloadFailure == key) return
        lastReloadFailure = key
        Log.warn(message, error)
        project.notify(
            "XMake project model was not updated",
            StringUtil.escapeXmlEntities(message) +
                (if (detail.isBlank()) "" else "<br/><br/>" + StringUtil.escapeXmlEntities(detail)) +
                "<br/><br/>The workspace keeps its previous model. Fix xmake.lua or the build " +
                "profile, then save it again.",
            NotificationType.WARNING,
        )
    }

    /** Synchronizes the roots with the platform's suspend entry point: it applies the
     *  roots and creates the bridge module the workspace-model entity hangs off. The
     *  reload already runs on a pooled thread. */
    private fun syncContentRoots(message: String) {
        runCatching { runBlocking { updateContentRoots() } }
            .onFailure { Log.warn(message, it) }
    }

    /** Maps the model's source batches into per-configuration resolve data and commits
     *  the whole model as one client update. The shape mirrors CLion's own
     *  ExternalOCWorkspaceUpdater: configurations plus compiler settings are registered,
     *  then a CompilerInfoCache session schedules the compiler probes that fill in the
     *  system headers, predefined macros and language features. */
    private fun commitModel(model: XMakeModel) {
        val workspace = OCWorkspace.getInstance(project)
        val modifiable = workspace.getModifiableModel(CLIENT_KEY)
        val cache = com.jetbrains.cidr.lang.workspace.compiler.CompilerInfoCache()
        val session = cache.createSession<String>(
            com.intellij.openapi.progress.EmptyProgressIndicator(),
            modifiable.interner,
        )
        // Every target gets the environment of its own primary toolchain, so a mixed
        // project (MSVC + MinGW, local + WSL) probes and debugs with the right toolset
        // and run environment instead of the first one in the configuration.
        val toolchainsByName = model.configuration.toolchains.associateBy { it.name }
        val environments = HashMap<String, com.jetbrains.cidr.cpp.toolchains.CPPEnvironment>()
        fun environmentFor(target: XMakeModelTarget): com.jetbrains.cidr.cpp.toolchains.CPPEnvironment {
            val primary = target.toolchains.firstNotNullOfOrNull { name ->
                toolchainsByName[name]?.takeIf { it.tools.isNotEmpty() }
            } ?: model.configuration.toolchains.firstOrNull()
            val key = primary?.name ?: ""
            return environments.getOrPut(key) {
                modelEnvironment(model, primary)
                    ?: throw IllegalStateException("No XMake toolkit is configured for this project")
            }
        }
        try {
            modifiable.setClientVersion(1)
            val mapper = modelPathMapper()
                ?: throw IllegalStateException("No XMake toolkit is configured for this project")
            val localBase = modelBaseDirectory(model, mapper)
                ?: throw IllegalStateException(
                    "The XMake project directory (" + model.project.dir + ") has no locally " +
                        "readable form; for SSH projects the sources must be synced to the " +
                        "local project directory.",
                )
            // The compile commands run in the host's own directory: a relative include
            // flag (-Iinc) must resolve where the compiler runs, not in the local sync
            // copy, or CLion looks for the header on the wrong machine.
            val workingDir = buildWorkingDirectory(model, localBase)
            val configuration = model.configuration
            val knownSources = mutableSetOf<String>()
            // A target can be renamed or deleted between reloads: the ids this model
            // committed last time (and any persisted from an earlier session) are
            // removed unless the new model still names them. The prefix keeps a
            // compilation database's configurations out of the set.
            val newIds = model.targets
                .map { CONFIG_ID_PREFIX + configuration.id + ":" + it.name }
                .toSet()
            (knownConfigIds - newIds).forEach { stale ->
                modifiable.getConfigurationById(stale)?.let { existing ->
                    runCatching { modifiable.removeConfiguration(existing) }
                }
            }
            session.setExpectedJobsCount(model.targets.size)
            val stats = CommitStats()
            for (target in model.targets) {
                val configId = CONFIG_ID_PREFIX + configuration.id + ":" + target.name
                // Same id as the previous commit: replace it instead of failing with
                // "already exists".
                modifiable.getConfigurationById(configId)?.let { existing ->
                    runCatching { modifiable.removeConfiguration(existing) }
                }
                val environment = environmentFor(target)
                val config = modifiable.addConfiguration(
                    configId,
                    target.name,
                    OCVariant(configuration.plat, configuration.arch, configuration.mode),
                    environment.supportedFileSeparators,
                )
                commitTarget(model, config, target, localBase, workingDir, environment, mapper, knownSources, stats)
                session.schedule(configId, config, environment, CLIENT_KEY)
                lastEnvironments[target.name] = environment
                lastEnvironment = environment
            }
            // The probes are asynchronous: wait for every scheduled job, otherwise the
            // settings are committed without their headers/defines/features (an empty
            // headerSearchPaths is exactly what "no system headers" looks like).
            val probeMessages = com.intellij.util.containers.MultiMap.create<
                String, com.jetbrains.cidr.lang.workspace.compiler.CompilerInfoCache.Message>()
            session.waitForAll(probeMessages)
            // The probe messages carry the reason a compiler could not be measured; a
            // silent empty header list is exactly a failed probe.
            for ((configId, messageList) in probeMessages.entrySet()) {
                for (message in messageList) {
                    Log.warn(
                        "Compiler probe [" + configId + "] " + message.getType() + ": " + message.getText(),
                    )
                }
            }
            if (probeMessages.isEmpty) {
                Log.info("Compiler probe returned no messages")
            }
            modifiable.preCommit()
            runBlocking { modifiable.commitAndContribute() }
            knownConfigIds = newIds
            knownSourcePaths = knownSources
            // A target the model no longer names must not keep serving its old
            // environment to the debugger.
            lastEnvironments.keys.retainAll(model.targets.map { it.name }.toSet())
            committedTargets = model.targets.associate { it.name to it.kind }
            val committed = OCWorkspace.getInstance(project).configurations
            Log.info(
                "Committed the XMake model: " + model.targets.size + " targets; OCWorkspace now has " +
                    committed.size + " configurations, sources=" + committed.sumOf { it.sources.size } +
                    ", module=" + (module?.name ?: "<none>"),
            )
            if (stats.skippedLanguages.isNotEmpty() || stats.missingFiles > 0) {
                Log.info(
                    "Sources the IDE could not resolve: languages=" + stats.skippedLanguages +
                        " (no CLion language kind), unreadable files=" + stats.missingFiles,
                )
            }
        } finally {
            runCatching { session.dispose() }
            modifiable.dispose()
        }
    }

    /** What one commit resolved vs skipped; the summary makes an incomplete model
     *  visible instead of just shrinking the source count. */
    private class CommitStats {
        val skippedLanguages = mutableSetOf<String>()
        var missingFiles = 0
        var committed = 0
    }

    /** Fills one resolve configuration from one model target: the compiler and the
     *  command's switches per language, and every source file of the batch. System
     *  headers, predefined macros and language features are left to the compiler probes
     *  scheduled by [commitModel] — the platform owns that knowledge. */
    private fun commitTarget(
        model: XMakeModel,
        config: OCResolveConfiguration.ModifiableModel,
        target: XMakeModelTarget,
        localBase: File,
        workingDir: File,
        environment: CidrToolEnvironment,
        mapper: RemotePathMapper,
        knownSources: MutableSet<String>,
        stats: CommitStats,
    ) {
        for (batch in target.sourcebatches) {
            val languageKind = languageKindOf(batch.language)
            if (languageKind == null) {
                // Unknown to the IDE (CUDA, ObjC, raw asm): the target loses those
                // sources, so say so instead of letting the source count shrink silently.
                stats.skippedLanguages += batch.language
                continue
            }
            val files = batch.files.filter { it.arguments.size > 1 }
            if (files.isEmpty()) continue

            val representative = files.first()
            val executable = target.toolchainExecutable(model, batch.language)
            val kind = compilerKindOf(executable, environment)
            // AC5's in-function `__asm { ... }` blocks are Microsoft-style asm; clangd
            // parses them only when told the dialect. The flag is parser-only: the probe
            // filter and the compile-file options filter both drop it, so armcc never
            // sees it.
            val parserSwitches = when (kind) {
                XMakeArmccCompilerKind -> listOf("-fasm-blocks")
                else -> emptyList()
            }
            // The precompiled header rides as a plain -include switch: the compiler
            // probe extracts it into the PCH mapping, no special workspace API needed.
            val pchSwitches = target.pch?.get(batch.language)?.takeIf(String::isNotBlank)
                ?.let { header -> listOf("-include", localFile(localBase, header, mapper)?.path ?: header) }
                ?: emptyList()
            val languageSettings = config.getLanguageCompilerSettings(languageKind)
            executable?.let {
                // The compiler is spelled for the toolkit host, exactly as the build runs
                // it: a WSL path becomes File("\usr\bin\gcc") — the form CLion's own WSL
                // toolchain uses and its process patch turns back into /usr/bin/gcc. A
                // \wsl.localhost UNC is a Windows file view and cannot execute an ELF, so
                // the probes would fail and leave every system include unresolved.
                languageSettings.setCompiler(kind, File(it), workingDir)
            }
            languageSettings.setCompilerSwitches(
                CidrCompilerSwitches(
                    probeSafeSwitches(representative.arguments.drop(1), representative.path) +
                        parserSwitches + pchSwitches,
                ),
            )

            val localFileSystem = LocalFileSystem.getInstance()
            for (file in files) {
                val resolved = localFile(localBase, file.path, mapper)
                if (resolved == null) {
                    stats.missingFiles++
                    continue
                }
                val source = localFileSystem.findFileByNioFile(resolved.toPath())
                if (source == null) {
                    stats.missingFiles++
                    continue
                }
                knownSources += resolved.path.replace(File.separatorChar, '/')
                stats.committed++
                val fileSettings = config.addSource(source, languageKind)
                fileSettings.setCompilerSwitches(
                    CidrCompilerSwitches(
                        probeSafeSwitches(file.arguments.drop(1), file.path) + parserSwitches + pchSwitches,
                    ),
                )
            }
        }
    }

    /** The settings switches of one command: the compile command minus its output and
     *  dependency-file flags. CLion's compiler probe reuses these switches for a
     *  preprocessing run (it adds -E / /E itself), so a `-c` together with a
     *  `-Fo build/....obj` makes the probe try to write an object file and fail before
     *  any header is found. The compile-file action rebuilds the output flags.
     */
    private fun probeSafeSwitches(arguments: List<String>, sourcePath: String?): List<String> {
        val dropValueFlags = setOf("-o", "-MF", "-MT", "-MQ", "-MJ", "/Fo", "/Fd", "/Fp", "/Fe")
        val dropFlags = setOf(
            "-c", "/c", "-S", "/S", "-E", "/E", "/EP", "/P",
            "-MD", "-MMD", "/MD", "/MDd", "/MT", "/MTd",
        )
        val dropPrefixes = listOf(
            "-o", "-Fo", "-Fd", "-Fp", "-Fe", "/Fo", "/Fd", "/Fp", "/Fe", "-MF", "--output=",
        )
        val result = mutableListOf<String>()
        var index = 0
        while (index < arguments.size) {
            val argument = arguments[index]
            when {
                argument in dropValueFlags -> index += if (index + 1 < arguments.size) 2 else 1
                argument in dropFlags -> index++
                dropPrefixes.any { argument.startsWith(it) } -> index++
                sourcePath != null && argument == sourcePath -> index++
                else -> {
                    result += argument
                    index++
                }
            }
        }
        return result
    }

    private fun XMakeModelTarget.toolchainExecutable(model: XMakeModel, language: String): String? {
        val toolKey = when (language) {
            "c" -> "cc"
            "c++" -> "cxx"
            else -> return null
        }
        val byName = model.configuration.toolchains.associateBy { it.name }
        // Prefer the target's declared toolchains; a declared entry may be an empty
        // shell (2.8.7 carries an "envs" pseudo toolchain with no tools), so fall
        // back to the first toolchain that actually provides the tool.
        for (name in toolchains) {
            byName[name]?.tools?.get(toolKey)?.let { return it }
        }
        for (toolchain in model.configuration.toolchains) {
            toolchain.tools[toolKey]?.let { return it }
        }
        return null
    }

    /** The mapper turning model paths into locally readable ones: identity for a local
     *  build, drvfs/wsl.localhost for WSL, and the local sync copy for SSH. */

    /** The local directory the model's relative paths resolve against. A WSL project
     *  directory (/mnt/<drive>/...) maps to its drive spelling: the platform's
     *  getWindowsPath falls back to a wsl.localhost UNC when the mount root cannot be
     *  resolved (a junctioned IDE home does that), and CLion treats such a UNC as
     *  "unknown sources" rather than project content. */
    private fun modelBaseDirectory(model: XMakeModel, mapper: RemotePathMapper): File? {
        val projectDir = model.project.dir
        if (projectDir.startsWith("/mnt/")) {
            return File(drvfsToWindows(projectDir))
        }
        return mapper.toLocal(Path.of(projectDir))?.toFile()
    }

    /** The working directory of the compile commands in the host's spelling: the local
     *  base for a local build, the project's own path where the compiler runs otherwise
     *  (drvfs or the remote host). CLion's host layer normalizes the separators and
     *  patches it into the distribution or the remote file system. */
    private fun buildWorkingDirectory(model: XMakeModel, localBase: File): File {
        val toolkit = project.projectModelToolkit()
        return when {
            toolkit == null || toolkit.host.type == ToolkitHostType.LOCAL -> localBase
            // CLion's WSL environment maps a Windows directory into the distribution;
            // a drvfs path spelled as /mnt/... would reach clangd as \mnt\...
            toolkit.host.type == ToolkitHostType.WSL -> localBase
            else -> File(model.project.dir)
        }
    }

    /** Resolves a model path to a locally readable file. A relative path (the model's
     *  own source spelling) resolves against the already-local [base] directory; only an
     *  absolute path needs the toolkit's remote-path mapper (system headers). */
    private fun localFile(base: File, path: String, mapper: RemotePathMapper): File? {
        val raw = Path.of(path)
        val resolved = if (raw.isAbsolute) {
            mapper.toLocal(raw)
        } else {
            runCatching { base.toPath().resolve(path) }.getOrNull()
        }
        return resolved?.toFile()?.let { runCatching { it.canonicalFile }.getOrDefault(it) }
    }

    private fun modelPathMapper(): RemotePathMapper? {
        val toolkit = project.projectModelToolkit() ?: return null
        val remoteRoot = runCatching { project.xmakeProjectDirectories.resolveProjectDirectory(toolkit) }
            .getOrNull() ?: return null
        return RemotePathMapper.forToolkit(toolkit, remoteRoot, project)
    }

    /** A [CPPEnvironment] that also carries the model's run environments. The platform
     *  host (and therefore the probes) comes from the environment; the toolset map alone
     *  can lack the compiler's own bin directory on PATH, which leaves e.g. an MSYS gcc
     *  unable to start (its runtime DLLs live there). */
    private class ModelEnvironment(
        toolchain: CPPToolchains.Toolchain,
        project: Project,
        contentRoot: File?,
        private val runenvs: Map<String, String>,
    ) : CPPEnvironment(toolchain, project, contentRoot) {
        override fun prepare(
            commandLine: com.intellij.execution.configurations.GeneralCommandLine,
            prepareFor: PrepareFor,
        ) {
            super.prepare(commandLine, prepareFor)
            for ((name, value) in runenvs) {
                commandLine.withEnvironment(name, value)
            }
        }
    }

    /** The Visual Studio installation root of a cl.exe path: everything before its
     *  "\VC\\" component. */
    private fun msvcRootOf(compilerPath: String): String? {
        val parts = compilerPath.replace('/', '\\').split('\\')
        val index = parts.indexOfFirst { it.equals("VC", ignoreCase = true) }
        return if (index > 1) parts.take(index).joinToString("\\") else null
    }

    /** The installation root of an already registered MSVC toolchain, if any. */
    private fun registeredMsvcRoot(): String? =
        runCatching {
            CPPToolchains.getInstance().toolchains
                .firstOrNull { it.toolSetKind == CPPToolSet.Kind.MSVC }
                ?.toolSetPath
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()

    /** The environment of the model: a real CPPEnvironment for the toolkit host. The
     *  compiler probes run through it (it owns the platform HostMachine), which is why a
     *  hand-built CidrToolEnvironment produced no system headers at all. The toolchain is
     *  constructed here and never registered in the CLion toolchain list.
     *  [primary] is the model toolchain of the target being committed; its tools choose
     *  the toolset and its run environments are carried into every probe command. */
    private fun modelEnvironment(model: XMakeModel, primary: XMakeModelToolchain?): CPPEnvironment? {
        val toolkit = project.projectModelToolkit() ?: return null
        return runCatching {
            val toolchain = CPPToolchains.Toolchain(com.intellij.util.system.OS.CURRENT)
            when (toolkit.host.type) {
                ToolkitHostType.WSL -> {
                    toolchain.setToolSetKind(CPPToolSet.Kind.WSL)
                    toolchain.toolSetPath = toolkit.host.wslDistributionOrNull()?.msId ?: return null
                }
                ToolkitHostType.SSH -> {
                    val config = toolkit.host.sshConfigOrNull() ?: return null
                    toolchain.hostData = com.jetbrains.cidr.system.HostData(config.id, config)
                }
                else -> {
                    // A local build: the toolset must match the compiler family, because
                    // the environment it prepares is what the probes run with. A GCC on
                    // Windows under the default MSVC toolset pollutes INCLUDE/LIB and the
                    // probe returns nothing.
                    val compiler = primary?.tools?.get("cxx")
                        ?: primary?.tools?.get("cc")
                        ?: model.configuration.toolchains
                            .firstNotNullOfOrNull { it.tools["cxx"] ?: it.tools["cc"] }
                    val compilerPath = (compiler ?: "").lowercase()
                    if (compilerPath.contains("cl.exe") || compilerPath.endsWith("/cl")) {
                        toolchain.setToolSetKind(CPPToolSet.Kind.MSVC)
                        // The MSVC toolset locates vcvarsall.bat from its installation root;
                        // without it every probe fails with "Cannot locate vcvarsall.bat".
                        val raw = compiler
                            ?: model.configuration.toolchains
                                .firstNotNullOfOrNull { it.tools["cxx"] ?: it.tools["cc"] }
                            .orEmpty()
                        toolchain.toolSetPath = msvcRootOf(raw)
                            ?: registeredMsvcRoot()
                            ?: toolchain.toolSetPath
                    } else {
                        toolchain.setToolSetKind(CPPToolSet.Kind.SYSTEM_WINDOWS_TOOLSET)
                    }
                }
            }
            toolchain.name = "XMake model"
            val runenvs = primary?.runenvs?.takeIf { envs -> envs.isNotEmpty() }
                ?: model.configuration.toolchains
                    .firstNotNullOfOrNull { it.runenvs.takeIf { envs -> envs.isNotEmpty() } }
                ?: emptyMap()
            ModelEnvironment(toolchain, project, contentRoot, runenvs)
        }.onFailure { Log.warn("Could not build the model environment", it) }.getOrNull()
    }

    private fun languageKindOf(language: String): OCLanguageKind? = when (language) {
        "c" -> CLanguageKind.C
        "c++" -> CLanguageKind.CPP
        else -> null
    }

    /** The roots of the workspace for the platform synchronizer: everything the resolve
     *  configurations cover, with the project's build and cache directories excluded. */
    override fun collectRootsInfo(contentRoot: File?): OCRootsSynchronizer.RootsInfo =
        createRootsInfo(
            OCWorkspace.getInstance(project).configurations,
            listOfNotNull(contentRoot),
            collectExcludeRoots(contentRoot),
            emptyList(),
        )

    /** The directories the platform must keep out of the project's source roots: the
     *  profile's configured build directory (the same one the build actions use) and
     *  xmake's cache. */
    override fun collectExcludeRoots(contentRoot: File?): List<File> {
        val excludes = XMakeBuildDirectoryExclusions.excludedDirectoryUrls(project).mapNotNull { url ->
            runCatching { File(VfsUtil.urlToPath(url)) }.getOrNull()
        }.toMutableList()
        if (contentRoot != null) {
            val root = contentRoot.toPath().normalize()
            excludes.removeIf { !it.toPath().normalize().startsWith(root) }
            val defaultBuild = File(contentRoot, DEFAULT_BUILD_DIRECTORY)
            if (excludes.none { it.toPath().normalize() == defaultBuild.toPath().normalize() }) {
                excludes += defaultBuild
            }
        }
        return excludes.distinct()
    }

    // -- persistence -----------------------------------------------------------

    override fun getState(): Element {
        val base = getBaseState()
        // The project directory is the link; a null content root only means "same as
        // the project directory" and must not discard the linked path.
        val element = if (base.myProjectDir != null) {
            base.createElement()
        } else {
            Element("state")
        }
        if (everLinked) {
            element.addContent(Element("option").setAttribute("name", "everLinked").setAttribute("value", "true"))
        }
        for (id in knownConfigIds) {
            element.addContent(Element("option").setAttribute("name", "configId").setAttribute("value", id))
        }
        return element
    }

    override fun noStateLoaded() {
    }

    override fun loadState(state: Element) {
        loadBaseState(CidrWorkspace.State.loadStateElement(state))
        for (option in state.getChildren("option")) {
            when (option.getAttributeValue("name")) {
                "configId" -> option.getAttributeValue("value")?.let { id ->
                    knownConfigIds = knownConfigIds + id
                }
                "everLinked" -> everLinked = true
                // "toolchainName" from older builds is ignored: the environment is derived
                // from the model, not from a stored CLion toolchain.
            }
        }
    }

    /** Project-open entry: the platform state names the linked directory. */
    override fun load(projectOpening: Boolean): Boolean {
        val result = super.load(projectOpening)
        val path = projectPathOrNull
        if (path != null && Files.isDirectory(path)) {
            linkWithProject(path, true)
            // A project that is linked has linked before, so it must keep the database
            // auto-link off after a later unlink.
            everLinked = true
            runReloadBlocking()
            warnAboutCoexistingCompilationDatabase()
        }
        return result
    }

    companion object {
        /** A save can raise several VFS events and a configure pass is expensive, so
         *  the reload waits for the burst to settle. */
        private const val AUTO_RELOAD_DELAY_MS: Long = 1_000

        /** Two events for one file change (create then write) must not schedule two
         *  configure passes. */
        private const val SOURCE_EVENT_DEDUPE_MS: Long = 5_000

        /** xmake's default build directory when a profile does not set one. */
        private const val DEFAULT_BUILD_DIRECTORY: String = "build"

        /** Compiled sources whose appearance or removal can change an xmake glob. */
        private val SOURCE_EXTENSIONS = setOf(
            "c", "cc", "cpp", "cxx", "c++", "m", "mm", "s", "asm", "cu",
        )

        /** IDE, build and VCS output: a generated source there does not belong to the
         *  project's globs and must not trigger a configure pass. */
        private val EXCLUDED_DIRECTORIES = setOf(".idea", ".xmake", "build", ".git", ".gradle")

        /** The OCWorkspace client key. The legacy key is what the platform's
         *  workspace-model contributor iterates (`getConfigurations()` for "Legacy",
         *  `getConfigurations(clientKey)` otherwise), and it is the key the Bazel
         *  plugin uses for the same direct-commit shape. */
        const val CLIENT_KEY: String = OCWorkspace.LEGACY_CLIENT_KEY

        /** The namespace of this model's configuration ids. A compilation database linked
         *  to the same project derives the same "<plat> | <arch> | <mode>" ids, and the
         *  workspace rejects two configurations with one id from different model sources. */
        private const val CONFIG_ID_PREFIX: String = "xmake:"
    }
}
