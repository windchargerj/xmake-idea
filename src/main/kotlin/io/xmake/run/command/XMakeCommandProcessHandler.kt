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
import com.intellij.execution.process.AnsiEscapeDecoder
import com.intellij.execution.process.KillableColoredProcessHandler
import com.intellij.execution.process.KillableProcessHandler
import com.intellij.execution.process.OSProcessHandler
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.process.ProcessListener
import com.intellij.execution.process.ProcessOutputType
import com.intellij.execution.process.ProcessOutputTypes
import com.intellij.execution.process.ProcessTerminatedListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.util.io.awaitExit
import io.xmake.shared.XMakeProblem
import io.xmake.utils.SystemUtils.parseProblem
import java.nio.file.InvalidPathException
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Owns the OS process of one XMake command. Construction starts the process immediately
 * and may throw ExecutionException, so callers must consume the handler right away,
 * through [awaitSuccessfulCompletion] or the platform's `startProcess` lifecycle.
 */
internal class XMakeCommandProcessHandler(
    private val project: Project,
    private val command: XMakeCommand,
    private val options: XMakeConsoleOptions = XMakeConsoleOptions(),
    private val onTextAvailable: (String, Key<*>) -> Unit = { _, _ -> },
    private val onProblems: (List<XMakeProblem>) -> Unit = {},
) {
    private val stdErr = StringBuilder()
    private val stdOut = StringBuilder()

    private val remotePathMapper = RemotePathMapper.forToolkit(command.toolkit, command.workingDirectory, project)
    val processHandler: OSProcessHandler = createProcessHandler()

    suspend fun awaitSuccessfulCompletion() {
        val exitCode = processHandler.awaitCommandExit {
            // A failed startNotify or a stuck output reader may never deliver the exit event.
            processHandler.process.destroyForcibly().awaitExit()
        }
        if (exitCode == 0) return
        // xmake prints its version refusal to stdout, so both streams feed the captured output.
        val output = listOf(stdErr.toString(), stdOut.toString())
            .map(String::trim).filter(String::isNotEmpty).joinToString("\n")
        throw XMakeCommandException(exitCode, command.commandLine.commandLineString, output)
    }

    private fun createProcessHandler(): OSProcessHandler {
        val process = try {
            command.createProcess(project)
        } catch (error: Exception) {
            throw ExecutionException("Failed to start XMake command: ${command.commandLine.commandLineString}", error)
        }
        return try {
            val handler = if (options.preserveAnsiEscapes) {
                KillableProcessHandler(process, command.commandLine.commandLineString, Charsets.UTF_8)
            } else {
                KillableColoredProcessHandler(process, command.commandLine.commandLineString, Charsets.UTF_8)
            }

            handler.addProcessListener(object : ProcessListener {
                override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
                    when {
                        ProcessOutputType.isStderr(outputType) -> stdErr.append(event.text)
                        ProcessOutputType.isStdout(outputType) -> stdOut.append(event.text)
                    }
                    onTextAvailable(event.text, outputType)
                }
            })

            if (options.showProblems) {
                val output = StringBuilder()
                handler.addProcessListener(object : ProcessListener {
                    override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
                        if (ProcessOutputType.isStdout(outputType) || ProcessOutputType.isStderr(outputType)) {
                            output.append(event.text)
                        }
                    }

                    override fun processTerminated(event: ProcessEvent) {
                        onProblems(parseProblems(output))
                    }
                })
            }
            if (options.showExitCode) {
                ProcessTerminatedListener.attach(handler, project)
            }
            handler
        } catch (error: Throwable) {
            // The handler may not be fully constructed, so force-kill the started process.
            runCatching { process.destroyForcibly() }
                .exceptionOrNull()
                ?.let(error::addSuppressed)
            throw ExecutionException("Failed to prepare XMake command: ${command.commandLine.commandLineString}", error)
        }
    }

    private fun parseProblems(output: CharSequence): List<XMakeProblem> {
        val path = try {
            Path.of(command.workingDirectory)
        } catch (_: InvalidPathException) {
            null
        }

        val plainOutput = StringBuilder()
        AnsiEscapeDecoder().escapeText(output.toString(), ProcessOutputTypes.STDOUT) { text, _ ->
            plainOutput.append(text)
        }
        return plainOutput.split(LINE_BREAK_REGEX)
            .mapNotNull { parseProblem(it.trim(), path) }
            .map(::withNavigablePath)
    }

    private fun withNavigablePath(problem: XMakeProblem): XMakeProblem {
        val remote = problem.resolvedPath ?: return problem
        val navigable = remotePathMapper.toLocal(remote) ?: return problem
        return problem.copy(navigablePath = navigable)
    }

    private companion object {
        val LINE_BREAK_REGEX = Regex("\\r\\n|\\n|\\r")
    }
}

/** A stop request is asynchronous. Keep the project lock until the handler reports exit. */
internal suspend fun ProcessHandler.awaitCommandExit(forceStopAndWait: suspend () -> Unit): Int {
    val exit = CompletableDeferred<Int>()
    val listener = object : ProcessListener {
        override fun processTerminated(event: ProcessEvent) {
            exit.complete(event.exitCode)
        }
    }
    addProcessListener(listener)
    try {
        try {
            startNotify()
        } catch (error: Throwable) {
            // Notifications may never start, so we cannot wait for a termination event here.
            withContext(NonCancellable) {
                runCatching { forceStopAndWait() }.exceptionOrNull()?.let(error::addSuppressed)
            }
            throw error
        }
        try {
            return exit.await()
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                if (!isProcessTerminated && !isProcessTerminating) {
                    runCatching { destroyProcess() }.exceptionOrNull()?.let(cancelled::addSuppressed)
                }
                if (withTimeoutOrNull(2.seconds) { exit.await() } == null) {
                    runCatching { forceStopAndWait() }.exceptionOrNull()?.let(cancelled::addSuppressed)
                }
            }
            throw cancelled
        }
    } finally {
        removeProcessListener(listener)
    }
}

/** One failed XMake command; the message stays short because [output] was already streamed
 *  live by the console, except on the captured path, which reads [output] itself. */
internal class XMakeCommandException(
    val exitCode: Int,
    commandLine: String,
    val output: String,
) : ExecutionException("XMake command failed with exit code $exitCode (command: $commandLine)")
