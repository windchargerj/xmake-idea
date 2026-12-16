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
 * @author      ruki
 * @file        XMakeInfoManager.kt
 *
 */
package io.xmake.project

import com.intellij.execution.ExecutionTargetListener
import com.intellij.execution.ExecutionTargetManager
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListenerBackgroundable
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.util.messages.Topic
import io.xmake.project.directory.XMakeProjectDirectoryManager
import io.xmake.project.directory.XMakeProjectDirectoryResolutionService
import io.xmake.project.directory.hasRootXMakeLua
import io.xmake.project.directory.hasXMakeProjectDirectorySource
import io.xmake.project.directory.isDescriptionVfsEvent
import io.xmake.project.directory.loadedDescriptionFiles
import io.xmake.project.profile.XMakeBuildOptions
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.profile.XMakeBuildProfileManager
import io.xmake.project.profile.queryXMakeBuildOptions
import io.xmake.project.target.discoverXMakeBuildTargets
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitInstallationKey
import io.xmake.project.toolkit.ToolkitListener
import io.xmake.project.toolkit.XMakeVersionRefusal
import io.xmake.project.toolkit.XMakeVersionRefusalException
import io.xmake.project.toolkit.installationKey
import io.xmake.run.command.XMakeCommandException
import io.xmake.run.command.linkedProjectModel
import io.xmake.run.command.withProfileCommands
import io.xmake.run.target.activeOrSingleXMakeBuildProfile
import io.xmake.utils.notify
import io.xmake.utils.publish
import io.xmake.utils.runLatestAfterCurrent
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.jetbrains.annotations.TestOnly

/** What changed in the project, for the readers that decide what to ask xmake again. */
enum class XMakeInfoChange {
    TOOLKIT,
    PROJECT_DIRECTORY,
    PROJECT_SCRIPT,
}

/** The answers of xmake a project caches, its build options and build targets, and the
 *  refusals its scripts make of an xmake version: a `set_xmakever` that asks for a newer one.
 *  A change of the toolkit, the project directory or a project script drops the cached answers,
 *  tells [Listener]s, and asks for the refusal again. */
@Service(Service.Level.PROJECT)
class XMakeInfoManager(
    val project: Project,
    scope: CoroutineScope,
) : Disposable {

    /** The refusal per installation, so run configuration checks can refuse without querying. */
    private val versionRefusals = ConcurrentHashMap<ToolkitInstallationKey, XMakeVersionRefusal>()

    private val buildOptions = CacheLayer<ToolkitInstallationKey, XMakeBuildOptions>(scope)
    private val buildTargets = CacheLayer<XMakeBuildProfile, List<String>>(scope)

    private val refusalsAskedFor = AtomicInteger()
    private val refusalsRun = AtomicInteger()

    private val messageBusConnection = project.messageBus.connect(this)

    /** The refusal lane: a burst of asks answers once, after the quiet of [REFUSAL_DEBOUNCE]. */
    private val refusalAsks = scope.runLatestAfterCurrent<XMakeBuildProfile>(REFUSAL_DEBOUNCE) { profile ->
        learnVersionRefusal(profile)
    }

    init {
        // The ask waits for trust: the project script loads to answer the toolchains listing.
        project.runWhenTrusted(this) { learnActiveProfileRefusal() }
        messageBusConnection.subscribe(
            ToolkitListener.TOPIC,
            ToolkitListener { invalidateCaches(XMakeInfoChange.TOOLKIT) },
        )
        messageBusConnection.subscribe(
            XMakeBuildProfileManager.TOPIC,
            XMakeBuildProfileManager.Listener { enqueueActiveProfile() },
        )
        messageBusConnection.subscribe(
            ExecutionTargetManager.TOPIC,
            ExecutionTargetListener { enqueueActiveProfile() },
        )
        messageBusConnection.subscribe(
            XMakeProjectDirectoryManager.TOPIC,
            XMakeProjectDirectoryManager.Listener { invalidateCaches(XMakeInfoChange.PROJECT_DIRECTORY) },
        )
        // A request dropped while the cached directory awareness lagged behind is retried here.
        messageBusConnection.subscribe(
            XMakeProjectDirectoryResolutionService.TOPIC,
            XMakeProjectDirectoryResolutionService.Listener { invalidateCaches(XMakeInfoChange.PROJECT_DIRECTORY) },
        )
        messageBusConnection.subscribe(
            VirtualFileManager.VFS_CHANGES_BG,
            object : BulkFileListenerBackgroundable {
                override fun after(events: MutableList<out VFileEvent>) {
                    val loaded = project.loadedDescriptionFiles
                    if (events.any { isDescriptionVfsEvent(it, loaded) }) {
                        invalidateCaches(XMakeInfoChange.PROJECT_SCRIPT)
                    }
                }
            },
        )
    }

    /** Loads the build options for [toolkit]; the listings are profile-independent (see
     *  [queryXMakeBuildOptions]), so the cache is keyed by the installation. */
    internal suspend fun loadBuildOptions(profile: XMakeBuildProfile, toolkit: Toolkit): XMakeBuildOptions {
        val options = buildOptions.obtain(toolkit.installationKey()) {
            project.queryXMakeBuildOptions(profile, toolkit)
        }
        updateVersionRefusal(toolkit, options.versionRefusal)
        return options
    }

    internal fun versionRefusal(toolkit: Toolkit): XMakeVersionRefusal? =
        versionRefusals[toolkit.installationKey()]

    /** A null refusal clears the entry; the next one raises the balloon again. */
    internal fun updateVersionRefusal(toolkit: Toolkit, refusal: XMakeVersionRefusal?) {
        val key = toolkit.installationKey()
        if (refusal == null) {
            versionRefusals.remove(key)
        } else if (versionRefusals.put(key, refusal) == null) {
            project.notify("The project needs a newer xmake", StringUtil.escapeXmlEntities(refusal.message))
        }
    }

    /** Loads the build targets of one profile; the discovery keeps its configure side effect,
     *  which a cache hit skips. A linked native workspace already carries the target list,
     *  so the run-configuration editor does not need another xmake query. */
    internal suspend fun loadBuildTargets(profile: XMakeBuildProfile): List<String> {
        if (project.activeOrSingleXMakeBuildProfile == profile) {
            val modelTargets = withContext(Dispatchers.IO) {
                project.linkedProjectModel()?.targets?.map { target -> target.name }
            }
            if (modelTargets != null) return modelTargets
        }
        return buildTargets.obtain(profile) { project.discoverXMakeBuildTargets(it) }
    }

    /** Drops the cached answers, tells [Listener]s what moved, and asks for the refusal again:
     *  the answers are the xmake's that gave them, and a script changes its `set_xmakever` at
     *  any save. */
    private fun invalidateCaches(change: XMakeInfoChange) {
        buildOptions.invalidate()
        buildTargets.invalidate()
        if (!project.isDisposed) {
            project.publish(TOPIC) { cachesChanged(change) }
        }
        enqueueActiveProfile()
    }

    /** Asks for the refusal of the active profile, once the project has a directory to ask in. */
    fun learnActiveProfileRefusal() {
        if (project.isDisposed || !project.hasXMakeProjectDirectorySource) return
        enqueueActiveProfile()
    }

    private fun enqueueActiveProfile() {
        if (project.isDisposed || !TrustedProjects.isProjectTrusted(project)) return
        val profile = project.activeOrSingleXMakeBuildProfile ?: return
        refusalAsks(profile)
        refusalsAskedFor.incrementAndGet()
    }

    /** For tests: how often a refusal ask was enqueued. */
    @get:TestOnly
    internal val refusalsAskedForCount: Int
        get() = refusalsAskedFor.get()

    /** For tests: how often a refusal ask started running, whatever it answered. */
    @get:TestOnly
    internal val refusalsRunCount: Int
        get() = refusalsRun.get()

    /** Learns from the `toolchains` listing whether the project script refuses the version of the
     *  profile's xmake, and records or clears the refusal of that installation: xmake loads the
     *  project script to answer that listing, and not to answer the apis listing, so a refusal
     *  never shows in the latter. A script that does not load, for a syntax error or an unknown
     *  api, says nothing about the version; the refusal then stays as it was, as the editor shows
     *  that failure in the file itself. */
    private suspend fun learnVersionRefusal(profile: XMakeBuildProfile) {
        refusalsRun.incrementAndGet()
        try {
            withContext(Dispatchers.IO) {
                // A request without a usable project directory only produces noise; the cached
                // flag may lag a just-configured directory, so the IDE root is checked on disk too.
                if (!project.hasXMakeProjectDirectorySource && !project.hasRootXMakeLua) {
                    return@withContext
                }
                val toolkit = profile.resolveToolkit(project)?.takeIf { it.isAvailable } ?: return@withContext
                project.withProfileCommands(profile, toolkit) {
                    // The active profile can change while a build owns the project queue.
                    if (!canCheckVersion(profile)) return@withProfileCommands
                    val refusal = try {
                        listing("toolchains")
                        null
                    } catch (error: XMakeVersionRefusalException) {
                        Log.warn(error.message)
                        error.refusal
                    }
                    if (canCheckVersion(profile)) updateVersionRefusal(toolkit, refusal)
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (notLoaded: XMakeCommandException) {
            Log.info("The project script did not load, so its version refusal stays as it was: ${notLoaded.output}")
        } catch (error: Exception) {
            Log.warn("Failed to learn the version refusal for profile ${profile.id}", error)
        }
    }

    private fun canCheckVersion(profile: XMakeBuildProfile): Boolean =
        !project.isDisposed && TrustedProjects.isProjectTrusted(project) && project.activeOrSingleXMakeBuildProfile == profile

    override fun dispose() {
        messageBusConnection.disconnect()
    }

    fun interface Listener {
        fun cachesChanged(change: XMakeInfoChange)
    }

    companion object {
        private val REFUSAL_DEBOUNCE = 300.milliseconds

        private val Log = logger<XMakeInfoManager>()

        @Topic.ProjectLevel
        val TOPIC: Topic<Listener> = Topic.create(
            "XMake info caches changed",
            Listener::class.java,
        )

        fun getInstance(project: Project): XMakeInfoManager =
            project.getService(XMakeInfoManager::class.java) ?: error("Failed to get XMakeInfoManager for $project")
    }
}

/** One map of cached query results, where in-flight loads join and invalidation cancels
 *  pending loads and drops values by generation. */
private class CacheLayer<K : Any, R : Any>(
    private val scope: CoroutineScope,
) {
    private val lock = Any()
    private val values = HashMap<K, R>()
    private val pending = HashMap<K, Deferred<Result<R>>>()
    private var generation = 0L

    /** Loads the value for [key], joining an in-flight load; [load] is the first caller's one,
     *  so concurrent callers with different loaders share its result. */
    suspend fun obtain(key: K, load: suspend (K) -> R): R {
        while (true) {
            val startGeneration: Long
            val deferred = synchronized(lock) {
                values[key]?.let { return it }
                startGeneration = generation
                pending[key] ?: startLoad(key, load)
            }
            val value = try {
                deferred.await().getOrThrow()
            } catch (error: CancellationException) {
                if (!currentCoroutineContext().isActive || !scope.isActive) {
                    throw error
                }
                continue
            }
            if (synchronized(lock) { startGeneration == generation }) return value
        }
    }

    /** The load runs in [scope] and captures its own failure, so a deferred nobody awaits
     *  cannot leak its exception. */
    private fun startLoad(key: K, load: suspend (K) -> R): Deferred<Result<R>> {
        val startGeneration = generation
        val deferred = scope.async(start = CoroutineStart.LAZY) {
            val result = try {
                Result.success(load(key))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
            result.getOrNull()?.let { value ->
                synchronized(lock) {
                    if (startGeneration == generation) {
                        values[key] = value
                    }
                }
            }
            result
        }
        pending[key] = deferred
        deferred.invokeOnCompletion {
            synchronized(lock) { pending.remove(key, deferred) }
        }
        deferred.start()
        return deferred
    }

    fun invalidate() {
        val cancelled = synchronized(lock) {
            generation++
            values.clear()
            pending.values.toList().also { pending.clear() }
        }
        cancelled.forEach { deferred -> deferred.cancel() }
    }
}
