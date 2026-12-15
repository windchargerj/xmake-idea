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
 * @file        XMakeReloadScheduler.kt
 *
 */

package io.xmake.clion.native

import com.intellij.notification.NotificationType
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.util.Alarm
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME
import io.xmake.project.directory.XMakeBuildDirectoryExclusions
import io.xmake.utils.notify
import java.io.File
import java.util.concurrent.locks.ReentrantLock

private val Log = logger<XMakeWorkspace>()

/** Debounces and serializes the XMake workspace reloads: the alarm, the lock and the
 *  classification of the VFS events that trigger a reload live here, and the class
 *  calls back into the workspace for the reload itself. */
internal class XMakeReloadScheduler(
    private val project: Project,
    private val workspace: XMakeWorkspace,
) {
    /** Debounces the automatic reload: one save can produce several VFS events, and a
     *  configure pass is expensive. The alarm runs on a pooled thread, where the
     *  model generation already belongs. */
    private val autoReloadAlarm = Alarm(Alarm.ThreadToUse.POOLED_THREAD, project)

    /** Serializes reloads: a change that arrives during one reload waits for the
     *  next one instead of committing two models concurrently. */
    private val reloadLock = ReentrantLock()

    /** The kind of the reload waiting for the alarm, or null when none waits. */
    @Volatile
    private var pendingKind: ReloadKind? = null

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

    /** The profile build directories in local spelling; a source event under one of
     *  them is generated output. Refreshed when the profiles or the project directory
     *  change, because the VFS listener thread must not resolve settings itself. */
    @Volatile
    private var excludedSourcePrefixes: Set<String> = emptySet()

    /** Regenerates and commits the model after the project's build description changed.
     *  Only linked projects reload: an unlinked workspace has no model to refresh. */
    internal fun scheduleAutoReload(reason: String) = scheduleReload(reason, ReloadKind.WithConfigure)

    internal fun scheduleSourceSetReload() =
        scheduleReload("a source file was added or removed", ReloadKind.SourcesOnly)

    private fun scheduleReload(reason: String, kind: ReloadKind) {
        if (!workspace.isLinked || project.isDisposed) return
        mergePending(kind)
        Log.info("Scheduling an XMake model reload: $reason" + if (kind == ReloadKind.WithConfigure) "" else " (no configure)")
        autoReloadAlarm.cancelAllRequests()
        autoReloadAlarm.addRequest({
            val kindNow = pendingKind ?: return@addRequest
            pendingKind = null
            if (!workspace.isLinked || project.isDisposed) return@addRequest
            runCatching { runAutoReload(kindNow) }
                .onFailure { notifyReloadFailure("The automatic XMake model reload failed", it) }
        }, AUTO_RELOAD_DELAY_MS)
    }

    /** Folds [kind] into the waiting reload: a source-only request must not downgrade
     *  a project-script change that scheduled before it. */
    private fun mergePending(kind: ReloadKind) {
        pendingKind = if (pendingKind == ReloadKind.WithConfigure) ReloadKind.WithConfigure else kind
    }

    /** Runs one automatic reload; a request that arrives while another reload is in
     *  flight is coalesced into a single follow-up run. */
    private fun runAutoReload(kind: ReloadKind) {
        if (!reloadLock.tryLock()) {
            // The alarm consumed this request, so it waits again behind the running reload.
            mergePending(kind)
            return
        }
        try {
            workspace.reloadModel(kind)
        } finally {
            reloadLock.unlock()
            scheduleWaitingReload()
        }
    }

    /** A manual link or a project-open reload waits for an automatic one to finish. */
    internal fun runReloadBlocking() {
        reloadLock.lock()
        try {
            workspace.reloadModel(ReloadKind.WithConfigure)
        } finally {
            reloadLock.unlock()
            // An automatic reload that arrived while this blocking run held the lock
            // could not run; schedule its coalesced follow-up now.
            scheduleWaitingReload()
        }
    }

    /** Schedules the reload that waited while another one ran, keeping its kind. */
    private fun scheduleWaitingReload() {
        val kind = pendingKind ?: return
        scheduleReload("a change arrived during the reload", kind)
    }

    internal fun isXMakeLuaEvent(event: VFileEvent): Boolean =
        event.file?.name?.equals(XMAKE_LUA_FILE_NAME, ignoreCase = true) == true

    /** A source set change can alter what xmake's globs collect. A content edit alone
     *  cannot, but the VFS coalesces "create then write" into one content event, so a
     *  source the last model does not contain is treated as an addition either way. */
    internal fun isSourceSetEvent(event: VFileEvent): Boolean {
        val path = projectSourcePath(event) ?: return false
        if (event is VFileContentChangeEvent && path in workspace.knownSourcePaths) return false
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
            workspace.linkedProjectDirectory()?.toString()?.let { add(it.replace(File.separatorChar, '/')) }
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

    internal fun refreshExcludedSourcePrefixes() {
        excludedSourcePrefixes = XMakeBuildDirectoryExclusions.buildDirectoryUrls(project)
            .mapNotNull { url ->
                runCatching { VfsUtil.urlToPath(url).replace(File.separatorChar, '/').trimEnd('/') }.getOrNull()
            }.toSet()
    }

    /** Reports one reload failure per distinct reason; the workspace keeps its last
     *  good model, so the user needs to know the editor is looking at stale data. */
    internal fun notifyReloadFailure(message: String, error: Throwable? = null) {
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

    /** The last reload succeeded, so an unchanged failure may be reported again. */
    internal fun clearReloadFailure() {
        lastReloadFailure = null
    }

    /** Drops the reload that waits for the alarm along with the alarm itself. */
    internal fun cancelAutoReloadRequests() {
        autoReloadAlarm.cancelAllRequests()
        pendingKind = null
    }

    internal fun lockReloads() {
        reloadLock.lock()
    }

    internal fun unlockReloads() {
        reloadLock.unlock()
    }

    companion object {
        /** A save can raise several VFS events and a configure pass is expensive, so
         *  the reload waits for the burst to settle. */
        private const val AUTO_RELOAD_DELAY_MS: Long = 1_000

        /** Two events for one file change (create then write) must not schedule two
         *  configure passes. */
        private const val SOURCE_EVENT_DEDUPE_MS: Long = 5_000

        /** Compiled sources whose appearance or removal can change an xmake glob. */
        private val SOURCE_EXTENSIONS = setOf(
            "c", "cc", "cpp", "cxx", "c++", "m", "mm", "s", "asm", "cu",
        )

        /** IDE, build and VCS output: a generated source there does not belong to the
         *  project's globs and must not trigger a configure pass. */
        private val EXCLUDED_DIRECTORIES = setOf(".idea", ".xmake", "build", ".git", ".gradle")
    }
}
