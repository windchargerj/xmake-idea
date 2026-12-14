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
 */
package io.xmake.run.command

import com.intellij.execution.ExecutionException
import com.intellij.execution.process.ProcessOutputType
import com.intellij.execution.ui.ConsoleViewContentType
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.serviceOrNull
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFileManager
import io.xmake.project.console.XMakeConsole
import io.xmake.project.directory.isDescriptionVfsEvent
import io.xmake.project.directory.XMakeProjectDirectoryManager
import io.xmake.project.profile.XMakeBuildProfileManager
import io.xmake.project.toolkit.ToolkitListener
import io.xmake.project.toolkit.XMakeVersionRefusal
import io.xmake.project.toolkit.XMakeVersionRefusalException
import io.xmake.shared.XMakeProblem
import io.xmake.utils.execute.ProcessTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

private val Log = logger<XMakeExecutor>()

@Service(Service.Level.PROJECT)
/** The one xmake command runner of this project. Every public entry other than [submit],
 *  [submitAfter], and [runExclusive] assumes the caller is inside one of those three. */
internal class XMakeExecutor(
    private val project: Project,
    private val coroutineScope: CoroutineScope,
) {
    private val lane = Dispatchers.Default.limitedParallelism(1)

    /** Configure signatures that succeeded recently: signature -> (recorded at, generation).
     *  All execution is serialized on the single lane, so plain maps are safe here. */
    private val recentConfigures = HashMap<String, Pair<Long, Long>>()

    /** Bumped whenever something that a configure depends on changed (project script,
     *  build profile, project directory, toolkit); entries from older generations
     *  never answer a lookup. */
    @Volatile
    private var configureGeneration = 0L

    init {
        val connection = project.messageBus.connect(coroutineScope)
        connection.subscribe(
            XMakeBuildProfileManager.TOPIC,
            XMakeBuildProfileManager.Listener { resetRecentConfigures() },
        )
        connection.subscribe(
            XMakeProjectDirectoryManager.TOPIC,
            XMakeProjectDirectoryManager.Listener { resetRecentConfigures() },
        )
        connection.subscribe(
            ToolkitListener.TOPIC,
            ToolkitListener { resetRecentConfigures() },
        )
        VirtualFileManager.getInstance().addAsyncFileListener({ events ->
            if (events.any { isDescriptionVfsEvent(it) }) {
                resetRecentConfigures()
            }
            null
        }, project)
    }

    /** Keeps the commands in one submitted operation from interleaving with another operation. */
    fun <T> submit(task: suspend () -> T): Deferred<T> =
        coroutineScope.async { runExclusive(task) }

    /**
     * Runs [before] first (outside the exclusive section — typically another separately
     * guarded operation, e.g. a [com.intellij.task.ProjectTaskManager] build, that must fully
     * finish before [task] starts), then runs [task] without interleaving it with another
     * XMake operation. The lane is entered with a plain dispatcher hop, so re-entering it
     * from [before] is safe.
     */
    fun <T> submitAfter(before: suspend () -> Unit, task: suspend () -> T): Deferred<T> =
        coroutineScope.async {
            before()
            runExclusive(task)
        }

    /** Runs a command operation without interleaving it with another XMake operation. */
    suspend fun <T> runExclusive(task: suspend () -> T): T = withContext(lane) { task() }

    suspend fun execute(
        console: XMakeConsole,
        command: XMakeCommand,
        options: XMakeConsoleOptions = XMakeConsoleOptions(),
    ) {
        try {
            runAndAwait(
                command,
                timeout = BUILD_TIMEOUT,
                options = options,
                onTextAvailable = { text, outputType ->
                    console.print(text, ConsoleViewContentType.getConsoleViewType(outputType))
                },
                beforeStart = { if (options.showConsole) console.showOutput() },
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            if (options.showOnFailure) console.showOutput()
            throw error
        }
    }

    suspend fun executeSilently(command: XMakeCommand) {
        runAndAwait(command, timeout = ACTION_TIMEOUT)
    }

    /** Captures stdout of one command. A project script that refuses this xmake version
     *  (its set_xmakever asks for a newer one) throws [XMakeVersionRefusalException] instead of
     *  the raw failure, so callers can tell the two apart. */
    suspend fun captureStandardOutput(command: XMakeCommand): String {
        val output = StringBuilder()
        try {
            runAndAwait(
                command,
                timeout = QUERY_TIMEOUT,
                onTextAvailable = { text, outputType ->
                    if (ProcessOutputType.isStdout(outputType)) output.append(text)
                },
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            val match = (error as? XMakeCommandException)?.output?.let(MINIMUM_VERSION::find) ?: throw error
            val (_, minimumVersion) = match.destructured
            throw XMakeVersionRefusalException(XMakeVersionRefusal(command.toolkit, minimumVersion), error)
        }
        return output.toString()
    }

    /** Awaits one build command with the Build view's output callbacks. */
    suspend fun awaitBuild(
        command: XMakeCommand,
        options: XMakeConsoleOptions,
        onTextAvailable: (String, Key<*>) -> Unit,
        onProblems: (List<XMakeProblem>) -> Unit,
    ) = runAndAwait(
        command,
        timeout = BUILD_TIMEOUT,
        options = options,
        onTextAvailable = onTextAvailable,
        onProblems = onProblems,
    )

    /** Runs [command] to successful completion. */
    private suspend fun runAndAwait(
        command: XMakeCommand,
        timeout: Duration,
        options: XMakeConsoleOptions = XMakeConsoleOptions(),
        onTextAvailable: (String, Key<*>) -> Unit = { _, _ -> },
        onProblems: (List<XMakeProblem>) -> Unit = {},
        beforeStart: () -> Unit = {},
    ) {
        if (project.isDisposed) {
            throw ExecutionException("Project was disposed before XMake could start")
        }
        // Every entry point (build, run, debug, model, compile database) runs its own
        // configure first; a configure that just succeeded for the same inputs has
        // nothing new to do.
        if (command.isConfigure && isConfigureRecent(command)) {
            Log.info("Skipped a repeated xmake configure (the same configure just succeeded)")
            return
        }

        beforeStart()
        try {
            withTimeout(timeout) {
                XMakeCommandProcessHandler(project, command, options, onTextAvailable, onProblems)
                    .awaitSuccessfulCompletion()
            }
        } catch (error: TimeoutCancellationException) {
            throw ProcessTimeoutException(
                "XMake command did not finish within $timeout: ${command.commandLine.commandLineString}",
                error,
            )
        }
        if (command.isConfigure) recordConfigure(command)
    }

    private fun isConfigureRecent(command: XMakeCommand): Boolean = synchronized(recentConfigures) {
        val entry = recentConfigures[configureSignature(command)] ?: return false
        val (recordedAt, generation) = entry
        generation == configureGeneration && System.currentTimeMillis() - recordedAt < CONFIGURE_REUSE_MS
    }

    private fun recordConfigure(command: XMakeCommand) = synchronized(recentConfigures) {
        recentConfigures[configureSignature(command)] = System.currentTimeMillis() to configureGeneration
    }

    private fun resetRecentConfigures() {
        synchronized(recentConfigures) {
            configureGeneration++
            recentConfigures.clear()
        }
    }

    private fun configureSignature(command: XMakeCommand): String =
        command.workingDirectory + "\u0000" + command.commandLine.environment[XMAKE_CONFIG_DIRECTORY_ENV] +
            "\u0000" + command.commandLine.commandLineString

    private companion object {
        val BUILD_TIMEOUT = 2.hours
        val ACTION_TIMEOUT = 10.minutes
        val QUERY_TIMEOUT = 5.minutes

        /** How long a successful configure answers a repeat of the same command. The
         *  window only has to cover one user action (build, target switch, model
         *  reload), not a long stretch: every mutation invalidates the gate. */
        const val CONFIGURE_REUSE_MS: Long = 15_000
    }
}

internal val Project.xmakeExecutor: XMakeExecutor
    get() = serviceOrNull() ?: error("Failed to get XMakeExecutor for $this")

// xmake's interpreter refuses the whole project script when its set_xmakever exceeds the
// running version; this text is identical on 2.8.7 and 3.x.
private val MINIMUM_VERSION = Regex("xmake v(\\S+) < v(\\S+), please run")
