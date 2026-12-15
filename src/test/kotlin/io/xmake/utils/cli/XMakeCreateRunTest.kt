package io.xmake.utils.cli

import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType.LOCAL
import junit.framework.TestCase
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking

/** One `xmake create` run: a finished run is answered whatever its exit, and the two shapes
 *  of a run that never answered carry the shared failure wording. */
class XMakeCreateRunTest : TestCase() {

    private val toolkit = Toolkit(name = "xmake", host = ToolkitHost(LOCAL), path = "unused")

    /** The command interpreter of this host, told to exit with [code]. */
    private fun exitingWith(code: Int): XMakeCommandLine =
        xmake(toolkit.copy(path = if (IS_WINDOWS_TEST_HOST) "cmd" else "sh")).apply {
            if (IS_WINDOWS_TEST_HOST) args("/c", "exit", "$code") else args("-c", "exit $code")
        }

    /** A command of this host that outlives the timeout of the test that asks for it, and
     *  ends by itself soon after. */
    private fun outlivingTheTimeout(): XMakeCommandLine =
        xmake(toolkit.copy(path = if (IS_WINDOWS_TEST_HOST) "ping" else "sleep")).apply {
            if (IS_WINDOWS_TEST_HOST) args("-n", "4", "127.0.0.1") else args("3")
        }

    fun testAFinishedRunIsAnsweredWhateverItsExit() {
        val exited = runBlocking { exitingWith(2).runCreate(project = null, timeout = 30.seconds) }

        assertEquals(2, exited.exitCode)
    }

    fun testAProcessThatCannotStartCarriesTheSharedWording() {
        val notStarted = runCatching {
            runBlocking { xmake(toolkit.copy(path = "xmake-not-installed-for-this-test")).runCreate(project = null, timeout = 30.seconds) }
        }.exceptionOrNull()

        assertTrue(notStarted is XMakeCreateException.NotStarted)
        assertTrue(notStarted!!.message!!.startsWith("Failed to start xmake (xmake-not-installed-for-this-test): "))
    }

    fun testARunPastItsTimeoutCarriesTheSharedWording() {
        val timedOut = runCatching {
            runBlocking { outlivingTheTimeout().runCreate(project = null, timeout = 2.seconds) }
        }.exceptionOrNull()

        assertTrue(timedOut is XMakeCreateException.TimedOut)
        assertEquals(
            "xmake create timed out after 2 seconds and was terminated",
            timedOut!!.message,
        )
    }

    private companion object {
        private val IS_WINDOWS_TEST_HOST =
            System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)
    }
}
