package io.xmake.utils.cli

import junit.framework.TestCase
import kotlin.time.Duration.Companion.seconds

/** A failed `xmake create` is told the same way wherever it runs: the wizard and Quick Start
 *  share one wording for the timeout, the exit failure, and the start failure. */
class XMakeCreateFailureTest : TestCase() {

    fun testTheTimeoutIsToldWithDurationAndTermination() {
        assertEquals(
            "xmake create timed out after 120 seconds and was terminated",
            xmakeCreateFailure(120.seconds),
        )
    }

    fun testTheExitIsToldWithTheDiagnostics() {
        assertEquals(
            "xmake create failed (exit=2): target 'demo' failed",
            xmakeCreateFailure(2, "target 'demo' failed"),
        )
    }

    fun testAStartFailureNamesTheInstallation() {
        assertEquals(
            "Failed to start xmake (/usr/bin/xmake): no such file",
            xmakeCreateFailure("no such file", "/usr/bin/xmake"),
        )
    }
}
