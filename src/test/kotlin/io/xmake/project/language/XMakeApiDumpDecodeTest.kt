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
        category.level = Level.ALL
        category.addHandler(capture)
    }

    override fun tearDown() {
        try {
            val category = Logger.getLogger("#io.xmake.project.language.XMakeApiDumpExporter")
            category.removeHandler(capture)
            category.level = null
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
    private fun awaitLeftOutLine(): Boolean {
        val deadline = System.currentTimeMillis() + 10_000
        while (records.none { it.level == java.util.logging.Level.WARNING && it.message.contains("left out") } &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(20)
        }
        return records.any { it.level == java.util.logging.Level.WARNING && it.message.contains("left out") }
    }

    fun testARegistrationThatFailsToDecodeIsNamedInTheLog() {
        val result = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
            payload(registrations = """[{"name": "rule"}]"""),
        )

        assertTrue(result is XMakeCatalogDecodeResult.Success)
        assertTrue(
            "no log line names the left-out registration: ${records.map { it.message }}",
            awaitLeftOutLine(),
        )
    }

    fun testAnEntryThatIsNoObjectIsNamedInTheLog() {
        val result = XMakeApiDumpExporter.decodeXMakeApiDumpPayload(
            payload(registrations = """["rule"]"""),
        )

        assertTrue(result is XMakeCatalogDecodeResult.Success)
        assertTrue(
            "no log line names the left-out registration: ${records.map { it.message }}",
            awaitLeftOutLine(),
        )
    }
}
