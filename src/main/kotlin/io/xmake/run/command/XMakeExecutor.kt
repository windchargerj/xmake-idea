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
import io.xmake.project.console.XMakeConsole
import io.xmake.project.toolkit.XMakeVersionRefusal
import io.xmake.project.toolkit.XMakeVersionRefusalException
import io.xmake.shared.XMakeProblem
import io.xmake.utils.execute.ProcessTimeoutException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val Log = logger<XMakeExecutor>()

/** One operation owns the project's configuration until all its commands have finished.
 *  A nested submission would have to wait for its own caller to release the mutex. */
internal class XMakeCommandQueue(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val mutex = Mutex()
    // submit is callable from non-suspending code. Follow the coroutine across thread switches.
    private val insideOperation = ThreadLocal<Boolean>()

    fun <T> submit(task: suspend () -> T): Deferred<T> = submitAfter({}, task)

    fun <T> submitAfter(before: suspend () -> Unit, task: suspend () -> T): Deferred<T> {
        checkOutsideOperation()
        return scope.async {
            before()
            runExclusive(task)
        }
    }

    suspend fun <T> runExclusive(task: suspend () -> T): T {
        checkOutsideOperation()
        return mutex.withLock {
            withContext(dispatcher + insideOperation.asContextElement(true)) {
                currentCoroutineContext().ensureActive()
                task()
            }
        }
    }

    private fun checkOutsideOperation() {
        check(insideOperation.get() != true) { "Cannot start another XMake operation inside a project operation" }
    }
}

/** Run commands sequentially inside [submit], [submitAfter] or [runExclusive]. */
@Service(Service.Level.PROJECT)
internal class XMakeExecutor(
    private val project: Project,
    coroutineScope: CoroutineScope,
) {
    private val queue = XMakeCommandQueue(coroutineScope)

    /** The configure runs this project answered lately, and what makes them stale. */
    private val recentConfigures = RecentConfigures(project, coroutineScope)

    fun <T> submit(task: suspend () -> T): Deferred<T> = queue.submit(task)

    /**
     * [before] may itself submit and await a build through [com.intellij.task.ProjectTaskManager].
     * Only acquire the project mutex for [task] once that build has finished.
     */
    fun <T> submitAfter(before: suspend () -> Unit, task: suspend () -> T): Deferred<T> =
        queue.submitAfter(before, task)

    /** Runs a command operation without interleaving it with another XMake operation. */
    suspend fun <T> runExclusive(task: suspend () -> T): T = queue.runExclusive(task)

    suspend fun execute(
        console: XMakeConsole,
        command: XMakeCommand,
        options: XMakeConsoleOptions = XMakeConsoleOptions(),
    ) {
        try {
            runAndAwait(
                command,
                timeout = BUILD_TIMEOUT,
                reporting = RunReporting(
                    options,
                    onTextAvailable = { text, outputType ->
                        console.print(text, ConsoleViewContentType.getConsoleViewType(outputType))
                    },
                ),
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
                reporting = RunReporting(
                    onTextAvailable = { text, outputType ->
                        if (ProcessOutputType.isStdout(outputType)) output.append(text)
                    },
                ),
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
        reporting = RunReporting(options, onTextAvailable = onTextAvailable, onProblems = onProblems),
    )

    /** How a run reports on its way: the console it configures, what each output line tells,
     *  and what each problem the command reports tells. */
    private class RunReporting(
        val options: XMakeConsoleOptions = XMakeConsoleOptions(),
        val onTextAvailable: (String, Key<*>) -> Unit = { _, _ -> },
        val onProblems: (List<XMakeProblem>) -> Unit = {},
    )

    /** Runs [command] to successful completion. */
    private suspend fun runAndAwait(
        command: XMakeCommand,
        timeout: Duration,
        reporting: RunReporting = RunReporting(),
        beforeStart: () -> Unit = {},
    ) {
        currentCoroutineContext().ensureActive()
        if (project.isDisposed) {
            throw ExecutionException("Project was disposed before XMake could start")
        }
        // The build profile (mode, plat, arch, toolchain) is written into the project
        // configuration by `xmake config` alone: build and run read the configuration but
        // offer no options of their own. Every entry point (build, run, debug, model,
        // compile database) therefore configures first, and a configure that just succeeded
        // for the same inputs has nothing new to do.
        val generation = recentConfigures.generation
        if (command.isConfigure && recentConfigures.justSucceeded(command)) {
            Log.info("Skipped a repeated xmake configure (the same configure just succeeded)")
            return
        }

        beforeStart()
        withTimeoutOrNull(timeout) {
            XMakeCommandProcessHandler(
                project, command, reporting.options, reporting.onTextAvailable, reporting.onProblems,
            ).awaitSuccessfulCompletion()
        } ?: throw ProcessTimeoutException(
            "XMake command did not finish within $timeout: ${command.commandLine.commandLineString}",
        )
        if (command.isConfigure) recentConfigures.record(command, generation)
    }

    private companion object {
        val BUILD_TIMEOUT = 2.hours
        val ACTION_TIMEOUT = 10.minutes
        val QUERY_TIMEOUT = 5.minutes
    }
}

internal val Project.xmakeExecutor: XMakeExecutor
    get() = serviceOrNull() ?: error("Failed to get XMakeExecutor for $this")

// xmake's interpreter refuses the whole project script when its set_xmakever exceeds the
// running version; this text is identical on 2.8.7 and 3.x.
private val MINIMUM_VERSION = Regex("xmake v(\\S+) < v(\\S+), please run")
