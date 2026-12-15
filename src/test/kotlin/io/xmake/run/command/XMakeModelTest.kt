package io.xmake.run.command

import com.intellij.openapi.diagnostic.logger
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Files
import java.nio.file.Path
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

/** A model file that answers no model leaves its own reason in the log: a file xmake never
 *  wrote, one it wrote unreadably, of broken content, without a section, with an entry of
 *  an unreadable shape, one naming another schema or naming no target do not stay
 *  indistinguishable nulls. */
class XMakeModelTest : BasePlatformTestCase() {

    private val temporaryDirectories = mutableListOf<Path>()

    /** The directory of one test's model files, taken along when the test ends. */
    private fun temporaryDirectory(): Path =
        Files.createTempDirectory("xmake-model-").also { directory ->
            temporaryDirectories.add(directory)
        }

    private val records = java.util.concurrent.CopyOnWriteArrayList<LogRecord>()
    private val capture: Handler =
        object : Handler() {
            override fun publish(record: LogRecord) {
                records.add(record)
            }
            override fun flush() {}
            override fun close() {}
        }

    /** Listens to the model log from here on. The logger factory configures the test run's
     *  JUL logging at its first ask and clears handlers attached before it, so this asks
     *  first and attaches after; the run keeps the info level of the parse off otherwise. */
    private fun listenToModelLog() {
        records.clear()
        val modelLogger = logger<XMakeModel>()
        modelLogger.setLevel(com.intellij.openapi.diagnostic.LogLevel.INFO)
        val category = Logger.getLogger("#io.xmake.run.command.XMakeModel")
        category.level = Level.ALL
        category.addHandler(capture)
    }

    override fun tearDown() {
        try {
            temporaryDirectories.forEach { it.toFile().deleteRecursively() }
            val category = Logger.getLogger("#io.xmake.run.command.XMakeModel")
            category.removeHandler(capture)
            category.level = null
        } finally {
            super.tearDown()
        }
    }

    /** The log lines the parse left, level and message. The pipeline of the run's logger
     *  hands a line over on its own schedule, so [awaitLine] waits for it. */
    private fun logged(): List<String> = records.map { it.level.toString() + " " + it.message }

    private fun awaitLine(expected: (String) -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + 10_000
        while (logged().none(expected) && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        return logged().any(expected)
    }

    fun testAModelThatAnswersNoModelNamesItsReasonInTheLog() {
        listenToModelLog()
        val directory = temporaryDirectory()

        // xmake never ran: there is no file to read.
        val missing = directory.resolve("project-model.json")
        assertNull(parseXMakeModel(missing))
        assertTrue(
            "no log line names the missing file: ${logged()}",
            awaitLine { it.startsWith("INFO") && it.contains(missing.toString()) },
        )

        // The file is there and cannot be read as a file: it is a directory.
        val unreadable: Path = directory.resolve("unreadable").also(Files::createDirectory)
        assertNull(parseXMakeModel(unreadable))
        assertTrue(
            "no log line says the file could not be read: ${logged()}",
            awaitLine { it.startsWith("WARN") && it.contains("Could not read") },
        )

        // xmake ran but the file it wrote is not JSON.
        val broken = directory.resolve("broken.json")
        Files.writeString(broken, "{ this is not json")
        assertNull(parseXMakeModel(broken))
        assertTrue(
            "no log line says the content is broken: ${logged()}",
            awaitLine { it.startsWith("WARN") && it.contains(broken.toString()) },
        )

        // A future exporter met this build: the file names another schema.
        val ofAnotherSchema = directory.resolve("newer-schema.json")
        Files.writeString(ofAnotherSchema, """{"version": "2", "targets": []}""")
        assertNull(parseXMakeModel(ofAnotherSchema))
        assertTrue(
            "no log line names the schema: ${logged()}",
            awaitLine { it.startsWith("WARN") && it.contains("schema") },
        )

        // The file reads, but it carries no project section.
        val withoutProject = directory.resolve("without-project.json")
        Files.writeString(withoutProject, """{"version": "1", "configuration": {}, "targets": []}""")
        assertNull(parseXMakeModel(withoutProject))
        assertTrue(
            "no log line says the project section is missing: ${logged()}",
            awaitLine { it.startsWith("WARN") && it.contains("carries no project section") },
        )

        // The file carries no configuration section.
        val withoutConfiguration = directory.resolve("without-configuration.json")
        Files.writeString(withoutConfiguration, """{"version": "1", "project": {"dir": "E:/demo"}, "targets": []}""")
        assertNull(parseXMakeModel(withoutConfiguration))
        assertTrue(
            "no log line says the configuration section is missing: ${logged()}",
            awaitLine { it.startsWith("WARN") && it.contains("carries no configuration section") },
        )

        // An entry of the file is not of the shape this build reads.
        val ofAnUnreadableShape = directory.resolve("unreadable-entry.json")
        Files.writeString(
            ofAnUnreadableShape,
            """{"version": "1", "project": {"dir": "E:/demo"}, "configuration": {"toolchains": ["clang"]},
                "targets": []}""",
        )
        assertNull(parseXMakeModel(ofAnUnreadableShape))
        assertTrue(
            "no log line says an entry has an unreadable shape: ${logged()}",
            awaitLine { it.startsWith("WARN") && it.contains("unreadable shape") },
        )
    }

    fun testAModelThatNamesNoTargetsAnswersNullAndNamesItInTheLog() {
        listenToModelLog()
        val empty = temporaryDirectory().resolve("project-model.json")
        Files.writeString(
            empty,
            """
            {"version": "1",
             "project": {"dir": "E:/demo"},
             "configuration": {"id": "c", "name": "n", "plat": "windows", "arch": "x64",
                               "mode": "release", "builddir": "build", "toolchains": []},
             "targets": []}
            """.trimIndent(),
        )

        assertNull(parseXMakeModel(empty))
        assertTrue(
            "no log line says the model names no targets: ${logged()}",
            awaitLine { it.startsWith("INFO") && it.contains("names no targets") },
        )
    }

    fun testAReadableModelAnswersTheParsedModel() {
        val good = temporaryDirectory().resolve("project-model.json")
        Files.writeString(
            good,
            """
            {"version": "1",
             "project": {"dir": "E:/demo"},
             "configuration": {"id": "c", "name": "n", "plat": "windows", "arch": "x64",
                               "mode": "release", "builddir": "build", "toolchains": []},
             "targets": [{"name": "demo", "kind": "binary", "deps": [], "toolchains": [],
                          "includedirs": [], "defines": [], "sourcebatches": []}]}
            """.trimIndent(),
        )

        assertEquals("E:/demo", requireNotNull(parseXMakeModel(good)).project.dir)
    }
}
