package io.xmake.run.command

import com.intellij.openapi.diagnostic.logger
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.system.OS
import io.xmake.project.XMakeSettings
import io.xmake.project.directory.XMakeProjectDirectoryState
import io.xmake.project.directory.xmakeProjectDirectories
import java.nio.file.Files
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import org.junit.Assume.assumeTrue

/** A compile commands database that answers no context leaves its reason in the log: a file
 *  that cannot be read, one whose entry is of an unreadable shape, and a path setting that
 *  does not spell a path of this machine do not stay indistinguishable nulls. */
class XMakeCompileCommandsContextTest : BasePlatformTestCase() {

    private val records = java.util.concurrent.CopyOnWriteArrayList<LogRecord>()
    private val capture: Handler =
        object : Handler() {
            override fun publish(record: LogRecord) {
                records.add(record)
            }
            override fun flush() {}
            override fun close() {}
        }

    /** Listens to the compile commands log from here on. The logger factory configures the
     *  test run's JUL logging at its first ask and clears handlers attached before it, so
     *  this asks first and attaches after. */
    private fun listenToContextLog() {
        records.clear()
        logger<XMakeCompileCommandsContext>().setLevel(com.intellij.openapi.diagnostic.LogLevel.INFO)
        val category = Logger.getLogger("#io.xmake.run.command.XMakeCompileCommandsContext")
        category.level = Level.ALL
        category.addHandler(capture)
    }

    override fun setUp() {
        super.setUp()
        directory = Files.createTempDirectory("xmake-cc-")
    }

    override fun tearDown() {
        try {
            directory.toFile().deleteRecursively()
            val category = Logger.getLogger("#io.xmake.run.command.XMakeCompileCommandsContext")
            category.removeHandler(capture)
            category.level = null
            project.xmakeProjectDirectories.replaceState(XMakeProjectDirectoryState())
            XMakeSettings.getInstance(project).loadState(XMakeSettings.State())
        } finally {
            super.tearDown()
        }
    }

    private var directory: java.nio.file.Path = java.nio.file.Path.of(".")

    private fun configureDirectory() {
        project.xmakeProjectDirectories.replaceState(XMakeProjectDirectoryState(localDirectory = directory.toString()))
    }

    /** The log lines so far, level and message. The run's logger pipeline hands a line over
     *  on its own schedule, and the reads under test follow one another in one test, so the
     *  last answer waits a moment for its line. */
    private fun logged(): List<String> = records.map { it.level.toString() + " " + it.message }

    private fun awaitLine(expected: (String) -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + 10_000
        while (logged().none(expected) && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        return logged().any(expected)
    }

    fun testAContextThatAnswersNothingNamesItsReasonInTheLog() {
        configureDirectory()
        listenToContextLog()

        // The database is there and is not a database.
        Files.writeString(directory.resolve(COMPILE_COMMANDS_FILE_NAME), "{ this is not a database")
        assertNull(compileCommandsContext(project))
        assertTrue(
            "no log line says the database is unreadable: ${logged()}",
            awaitLine { it.startsWith("WARN") && (it.contains("could not be read") || it.contains("not a readable")) },
        )

        // The database reads, but its entry carries no readable arguments.
        Files.writeString(directory.resolve(COMPILE_COMMANDS_FILE_NAME), """[{"arguments": "cl.exe"}]""")
        assertNull(compileCommandsContext(project))
        assertTrue(
            "no log line says the entry's arguments are unreadable: ${logged()}",
            awaitLine { it.startsWith("WARN") && it.contains("arguments") },
        )

        // The entry's directory is not of a readable shape: the context comes without it.
        Files.writeString(
            directory.resolve(COMPILE_COMMANDS_FILE_NAME),
            """[{"arguments": ["cl.exe"], "directory": {"path": "E:/demo"}}]""",
        )
        assertNull(compileCommandsContext(project)?.workingDirectory)
        assertTrue(
            "no log line says the entry's directory is unreadable: ${logged()}",
            awaitLine { it.startsWith("WARN") && it.contains("directory of an unreadable shape") },
        )

        // The setting names an absolute path, which only Windows refuses.
        assumeTrue("the setting names an absolute path, which only Windows refuses", OS.CURRENT == OS.Windows)
        XMakeSettings.getInstance(project).compileCommandsPath("C:/elsewhere")
        assertNull(compileCommandsFile(project))
        assertTrue(
            "no log line says the setting spells no path: ${logged()}",
            awaitLine { it.startsWith("WARN") && it.contains("does not spell") },
        )
    }
}
