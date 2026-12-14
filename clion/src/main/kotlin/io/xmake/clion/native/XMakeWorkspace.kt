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
import com.jetbrains.cidr.lang.workspace.OCWorkspace
import com.jetbrains.cidr.project.workspace.CidrWorkspace
import com.jetbrains.cidr.project.workspace.OCRootsSynchronizer
import io.xmake.clion.compdb.detachCompilationDatabase
import io.xmake.project.profile.XMakeBuildProfileManager
import io.xmake.run.command.parseXMakeModel
import io.xmake.run.command.generateProjectModel
import io.xmake.run.command.refreshProjectModel
import io.xmake.project.directory.XMakeBuildDirectoryExclusions
import io.xmake.project.directory.XMakeProjectDirectoryManager
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.run.command.compileCommandsFile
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

    /** Commits the generated model and owns its committed state: the configuration
     *  ids, the source paths and the per-target debugger environments. */
    private val committer = XMakeModelCommitter(project, this)

    /** The target names of the last committed model; empty when unlinked. */
    fun committedTargetNames(): Set<String> = committer.committedTargets.keys

    /** The environment for the debugger, or null before the first commit. */
    fun debuggerEnvironment(targetName: String?): com.jetbrains.cidr.cpp.toolchains.CPPEnvironment? =
        targetName?.let { committer.lastEnvironments[it] } ?: committer.lastEnvironment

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
        if (event is VFileContentChangeEvent && path in committer.knownSourcePaths) return false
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
        detachCompilationDatabase(project, "the native XMake model took over")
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
        if (!isLinked && committer.knownConfigIds.isEmpty()) {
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
            committer.knownConfigIds = emptySet()
            committer.knownSourcePaths = emptySet()
            committer.lastEnvironments.clear()
            committer.lastEnvironment = null
            committer.committedTargets = emptyMap()
        } finally {
            reloadLock.unlock()
        }
        detachCompilationDatabase(project, "the native XMake model was unlinked")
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
        val commitFailure = runCatching { committer.commitModel(model) }.exceptionOrNull()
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
        for (id in committer.knownConfigIds) {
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
                    committer.knownConfigIds = committer.knownConfigIds + id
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
        internal const val CONFIG_ID_PREFIX: String = "xmake:"
    }
}
