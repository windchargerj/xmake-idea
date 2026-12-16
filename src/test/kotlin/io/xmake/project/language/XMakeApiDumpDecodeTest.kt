package io.xmake.project.language

import com.intellij.openapi.diagnostic.logger
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

/** A dump whose runtime registrations partly fail to decode still answers, and each left-out
 *  entry is named in the log: the answer is served with what decoded, minus what did not. */
class XMakeApiDumpDecodeTest : BasePlatformTestCase() {

    private val records = java.util.concurrent.CopyOnWriteArrayList<LogRecord>()
    private var previousLevel: Level? = null
    private val capture: Handler =
        object : Handler() {
            override fun publish(record: LogRecord) {
                records.add(record)
            }
            override fun flush() {}
            override fun close() {}
        }

    /** Listens to the dump decoder's log. The logger factory configures the test run's JUL
     *  logging at its first ask and clears handlers attached before it, so this asks first
     *  and attaches after. */
    override fun setUp() {
        super.setUp()
        logger<XMakeApiDumpExporter>()
        records.clear()
        val category = Logger.getLogger("#io.xmake.project.language.XMakeApiDumpExporter")
        previousLevel = category.level
        category.level = Level.ALL
        category.addHandler(capture)
    }

    override fun tearDown() {
        try {
            val category = Logger.getLogger("#io.xmake.project.language.XMakeApiDumpExporter")
            category.removeHandler(capture)
            category.level = previousLevel
        } finally {
            super.tearDown()
        }
    }

    /** One dump payload with [registrations] in place of its runtime registrations. */
    private fun payload(registrations: String): String =
        """
        {"schema_version": 2, "apis": {}, "runtime_api_registrations": $registrations}
        """.trimIndent()

    /** Whether a warning naming a left-out registration arrived, waited for since the run's
     *  logger pipeline hands lines over on its own schedule. */
    private fun awaitLeftOutLine(reason: String) {
        fun seen() = records.any {
            it.level == Level.WARNING && it.message.contains("registration #1 $reason") && it.message.contains("left out")
        }
        val deadline = System.currentTimeMillis() + 10_000
        while (!seen() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        assertTrue("Missing warning for registration #1 ($reason). Log was ${records.map { it.message }}", seen())
    }

    private fun assertSkipsOnlyBrokenRegistration(broken: String, reason: String) {
        val registrations = """
            [
              {"name":"set_project","provider":"project.apis","api_type":"values"},
              $broken,
              {"name":"set_config","provider":"project.apis","api_type":"keyvalues"}
            ]
        """.trimIndent()
        val result = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
            payload(registrations),
        )

        assertTrue(result is XMakeCatalogDecodeResult.Success)
        assertEquals(
            listOf(
                XMakeRuntimeApiRegistration("set_project", "project.apis", "values"),
                XMakeRuntimeApiRegistration("set_config", "project.apis", "keyvalues"),
            ),
            (result as XMakeCatalogDecodeResult.Success).value.runtimeApiRegistrations,
        )
        awaitLeftOutLine(reason)
    }

    fun testARegistrationThatFailsToDecodeIsNamedInTheLog() {
        assertSkipsOnlyBrokenRegistration("""{"name": "rule"}""", "is of an unreadable shape")
    }

    fun testAnEntryThatIsNoObjectIsNamedInTheLog() {
        assertSkipsOnlyBrokenRegistration("\"rule\"", "is not an object")
    }
}
