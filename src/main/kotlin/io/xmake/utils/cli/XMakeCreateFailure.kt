package io.xmake.utils.cli

import com.intellij.execution.process.ProcessNotCreatedException
import com.intellij.openapi.project.Project
import io.xmake.utils.execute.CommandResult
import io.xmake.utils.execute.ProcessTimeoutException
import io.xmake.utils.execute.failureDetail
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The failure of one `xmake create` run, told the same way wherever it runs: the wizard
 *  aborts with it, Quick Start shows it as a balloon. The tail of [output] is quoted, the
 *  diagnostics that name the failure sitting at its end. */
internal fun xmakeCreateFailure(exitCode: Int, output: String): String =
    "xmake create failed (exit=$exitCode): ${failureDetail(output)}"

internal fun xmakeCreateFailure(timeout: Duration): String =
    "xmake create timed out after ${timeout.inWholeSeconds} seconds and was terminated"

internal fun xmakeCreateFailure(notStarted: String, installation: String): String =
    "Failed to start xmake ($installation): $notStarted"

/** How long the wizard and Quick Start wait for one `xmake create`. */
internal val XMAKE_CREATE_TIMEOUT: Duration = 120.seconds

/** A `xmake create` run that failed before it could answer: the process could not start, or
 *  the run did not exit within its timeout. [message] tells it the shared way. */
internal sealed class XMakeCreateException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause) {

    /** The process could not start. */
    class NotStarted(message: String, cause: Throwable? = null) : XMakeCreateException(message, cause)

    /** The run did not exit within its timeout and was terminated. */
    class TimedOut(message: String, cause: Throwable? = null) : XMakeCreateException(message, cause)
}

/** Runs one `xmake create` for [project] and waits [timeout] for it to exit. A run that
 *  could not start or did not exit within [timeout] throws [XMakeCreateException]; the exit
 *  it reached is the caller's to interpret. */
internal suspend fun XMakeCommandLine.runCreate(project: Project?, timeout: Duration): CommandResult =
    try {
        execute(project, timeout)
    } catch (error: ProcessNotCreatedException) {
        throw XMakeCreateException.NotStarted(xmakeCreateFailure(error.message ?: "unknown error", installation.executable), error)
    } catch (error: IOException) {
        // Local and WSL starts throw a raw IOException from ProcessBuilder.
        throw XMakeCreateException.NotStarted(xmakeCreateFailure(error.message ?: "unknown error", installation.executable), error)
    } catch (error: ProcessTimeoutException) {
        throw XMakeCreateException.TimedOut(xmakeCreateFailure(timeout), error)
    }
