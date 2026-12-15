package io.xmake.tools.snapshot

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.charset.StandardCharsets
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DocsSnapshotGeneratorTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun generatedSnapshotMatchesReferenceFixtureByteForByte() {
        val fixture = fixtureDir()
        val outFile = File(temp.root, "snapshot.json")
        val log = ByteArrayOutputStream()

        val exit = run(
            arrayOf(
                "--docs=${File(fixture, "docs").absolutePath}",
                "--runtime=${File(fixture, "runtime-dump.txt").absolutePath}",
                "--previous=${File(fixture, "previous.json").absolutePath}",
                "--out=${outFile.absolutePath}",
            ),
            PrintStream(log, true, StandardCharsets.UTF_8),
        )

        assertEquals(log.toString(StandardCharsets.UTF_8), 0, exit)
        assertArrayEquals(
            File(fixture, "expected-snapshot.json").readBytes(),
            outFile.readBytes(),
        )
        assertTrue(log.toString(StandardCharsets.UTF_8).contains("drift against runtime 3.1.2+HEAD.5d21e9daf"))
    }

    @Test
    fun untypedArgumentStopsGeneration() {
        val docs = writeSinglePage(
            """
            ## set_bad

            #### Function Prototype

            ```lua
            set_bad(name)
            ```
            """.trimIndent(),
        )
        val outFile = File(temp.root, "out.json")
        val log = ByteArrayOutputStream()

        val exit = run(
            arrayOf("--docs=${docs.absolutePath}", "--out=${outFile.absolutePath}", "--previous=${File(temp.root, "none.json").absolutePath}"),
            PrintStream(log, true, StandardCharsets.UTF_8),
        )

        assertEquals(1, exit)
        assertTrue(log.toString(StandardCharsets.UTF_8).contains("name"))
    }

    @Test
    fun untypedOptionStopsGeneration() {
        val docs = writeSinglePage(
            """
            ## set_bad_opt

            #### Function Prototype

            ```lua
            set_bad_opt(name: <string>, {flag = boolean})
            ```
            """.trimIndent(),
        )
        val outFile = File(temp.root, "out.json")
        val log = ByteArrayOutputStream()

        val exit = run(
            arrayOf("--docs=${docs.absolutePath}", "--out=${outFile.absolutePath}", "--previous=${File(temp.root, "none.json").absolutePath}"),
            PrintStream(log, true, StandardCharsets.UTF_8),
        )

        assertEquals(1, exit)
        assertTrue(log.toString(StandardCharsets.UTF_8).contains("flag = boolean"))
    }

    @Test
    fun malformedReturnTypeStopsGeneration() {
        val docs = writeSinglePage(
            """
            ## get_bad

            #### Function Prototype

            ```lua
            get_bad(name: <string>): string
            ```
            """.trimIndent(),
        )
        val outFile = File(temp.root, "out.json")
        val log = ByteArrayOutputStream()

        val exit = run(
            arrayOf("--docs=${docs.absolutePath}", "--out=${outFile.absolutePath}", "--previous=${File(temp.root, "none.json").absolutePath}"),
            PrintStream(log, true, StandardCharsets.UTF_8),
        )

        assertEquals(1, exit)
        assertTrue(log.toString(StandardCharsets.UTF_8).contains(": string"))
    }

    @Test
    fun unframedJsonRuntimeDumpIsAccepted() {
        val fixture = fixtureDir()
        val dumpText = File(fixture, "runtime-dump.txt").readText(StandardCharsets.UTF_8)
        val plainDump = File(temp.root, "plain-dump.json").apply {
            writeText(dumpText.substringAfter("\n"), StandardCharsets.UTF_8)
        }
        val outFile = File(temp.root, "snapshot.json")
        val log = ByteArrayOutputStream()

        val exit = run(
            arrayOf(
                "--docs", File(fixture, "docs").absolutePath,
                "--runtime", plainDump.absolutePath,
                "--previous", File(fixture, "previous.json").absolutePath,
                "--out", outFile.absolutePath,
            ),
            PrintStream(log, true, StandardCharsets.UTF_8),
        )

        assertEquals(0, exit)
        assertTrue(log.toString(StandardCharsets.UTF_8).contains("drift against runtime 3.1.2+HEAD.5d21e9daf"))
    }

    @Test
    fun runtimeVersionIsRecordedAsSnapshotBaseline() {
        val fixture = fixtureDir()
        val outFile = File(temp.root, "snapshot.json")
        val log = ByteArrayOutputStream()

        val exit = run(
            arrayOf(
                "--docs=${File(fixture, "docs").absolutePath}",
                "--runtime=${File(fixture, "runtime-dump.txt").absolutePath}",
                "--previous=${File(fixture, "previous.json").absolutePath}",
                "--out=${outFile.absolutePath}",
            ),
            PrintStream(log, true, StandardCharsets.UTF_8),
        )

        assertEquals(0, exit)
        val root = Json.parseToJsonElement(outFile.readText(StandardCharsets.UTF_8)).jsonObject
        assertEquals("3.1.2+HEAD.5d21e9daf", root["xmake_version"]?.jsonPrimitive?.content)
        val signatures = requireNotNull(root["signatures"]?.jsonObject) { "Missing signatures object" }
        assertTrue("set_kind" in signatures)
        assertEquals(10, signatures.size)
    }

    @Test
    fun omittingRuntimePreservesPreviousBaselineVersion() {
        val fixture = fixtureDir()
        val firstOut = File(temp.root, "first.json")
        val secondOut = File(temp.root, "second.json")
        val log = ByteArrayOutputStream()

        assertEquals(
            0,
            run(
                arrayOf(
                    "--docs=${File(fixture, "docs").absolutePath}",
                    "--runtime=${File(fixture, "runtime-dump.txt").absolutePath}",
                    "--previous=${File(fixture, "previous.json").absolutePath}",
                    "--out=${firstOut.absolutePath}",
                ),
                PrintStream(log, true, StandardCharsets.UTF_8),
            ),
        )
        assertEquals(
            0,
            run(
                arrayOf(
                    "--docs=${File(fixture, "docs").absolutePath}",
                    "--previous=${firstOut.absolutePath}",
                    "--out=${secondOut.absolutePath}",
                ),
                PrintStream(log, true, StandardCharsets.UTF_8),
            ),
        )

        assertArrayEquals(firstOut.readBytes(), secondOut.readBytes())
        val root = Json.parseToJsonElement(secondOut.readText(StandardCharsets.UTF_8)).jsonObject
        assertEquals("3.1.2+HEAD.5d21e9daf", root["xmake_version"]?.jsonPrimitive?.content)
    }

    @Test
    fun everyEntryNamesWhereItsFactsComeFrom() {
        val fixture = fixtureDir()
        val outFile = File(temp.root, "snapshot.json")

        assertEquals(0, generate(fixture, outFile))

        val root = Json.parseToJsonElement(outFile.readText(StandardCharsets.UTF_8)).jsonObject
        val signatures = requireNotNull(root["signatures"]?.jsonObject)
        assertEquals(
            mapOf(
                "add_files" to "docs",
                "get_config" to "docs",
                "on_build_file" to "docs",
                "on_config" to "docs",
                "on_load" to "docs",
                "rule.on_config" to "docs",
                "toolchain.on_load" to "docs",
                "set_kind" to "kept",
                "target.set_targetdir" to "manual",
                "target_end" to "manual",
            ),
            signatures.mapValues { (_, record) -> record.jsonObject.getValue("origin").jsonPrimitive.content },
        )
        assertNull("a run without --docs-commit names none", root["docs_commit"])
    }

    @Test
    fun strictStopsForAKeptFactTheRegistryDoesNotName() {
        val fixture = fixtureDir()
        val registry = registry()
        val outFile = File(temp.root, "out.json")
        val log = ByteArrayOutputStream()

        val exit = generate(fixture, outFile, log, strict = true, docsCommit = "1be02635", registry = registry)

        assertEquals(1, exit)
        val output = log.toString(StandardCharsets.UTF_8)
        assertTrue(output, "entry no page describes, not registered: target_end" in output)
        assertTrue(output, "entry no page describes, not registered: target.set_targetdir" in output)
        assertTrue(output, "values the pages do not list, not registered: set_kind.kind: [moduleonly]" in output)
        assertFalse("a strict run that stops writes no snapshot", outFile.exists())
    }

    @Test
    fun strictPassesOnceEveryKeptFactIsRegisteredAndRecordsTheDocsCommit() {
        val fixture = fixtureDir()
        val registry = registry(
            """[{"reason": "kept for the tests", "names": ["target.set_targetdir", "target_end"]}]""",
            """[{"reason": "the checker accepts it", "of": {"set_kind.kind": ["binary", "moduleonly"]}}]""",
        )
        val outFile = File(temp.root, "out.json")
        val log = ByteArrayOutputStream()

        val exit = generate(fixture, outFile, log, strict = true, docsCommit = "1BE02635C9A4EE3A2F4E29A7C17F34C39AAE0B89", registry = registry)

        val output = log.toString(StandardCharsets.UTF_8)
        assertEquals(output, 0, exit)
        val root = Json.parseToJsonElement(outFile.readText(StandardCharsets.UTF_8)).jsonObject
        assertEquals("1be02635c9a4ee3a2f4e29a7c17f34c39aae0b89", root["docs_commit"]?.jsonPrimitive?.content)
        assertFalse(output, "WARNING: registration no longer needed" in output)
    }

    @Test
    fun strictStopsForARegistrationTheRunNoLongerNeeds() {
        val fixture = fixtureDir()
        val registry = registry(
            """[{"reason": "kept for the tests", "names": ["target.set_targetdir", "target_end", "add_files"]}]""",
            """[{"reason": "kept for the tests", "of": {"set_kind.kind": ["moduleonly"], "on_load.script": ["a value the pages list"]}}]""",
        )
        val outFile = File(temp.root, "out.json")
        val log = ByteArrayOutputStream()

        val exit = generate(fixture, outFile, log, strict = true, docsCommit = "1be02635", registry = registry)

        assertEquals(1, exit)
        val output = log.toString(StandardCharsets.UTF_8)
        assertTrue(output, "entry add_files" in output)
        assertTrue(output, "values on_load.script" in output)
    }

    @Test
    fun anUnusedRegistrationIsReportedWithoutStoppingAPlainRun() {
        val fixture = fixtureDir()
        val registry = registry("""[{"reason": "kept for the tests", "names": ["target_end", "add_files"]}]""")
        val outFile = File(temp.root, "out.json")
        val log = ByteArrayOutputStream()

        assertEquals(0, generate(fixture, outFile, log, registry = registry))
        assertTrue(log.toString(StandardCharsets.UTF_8), "WARNING: registration no longer needed: entry add_files" in log.toString(StandardCharsets.UTF_8))
    }

    @Test
    fun strictNeedsTheDocsCommit() {
        val fixture = fixtureDir()
        val outFile = File(temp.root, "out.json")
        val log = ByteArrayOutputStream()

        val exit = generate(fixture, outFile, log, strict = true)

        assertEquals(1, exit)
        assertTrue(log.toString(StandardCharsets.UTF_8), "--strict needs --docs-commit" in log.toString(StandardCharsets.UTF_8))
    }

    @Test
    fun aDocsCommitThatIsNoCommitIdIsRefused() {
        val fixture = fixtureDir()
        val outFile = File(temp.root, "out.json")
        val log = ByteArrayOutputStream()

        assertEquals(1, generate(fixture, outFile, log, docsCommit = "latest"))

        assertFalse(outFile.exists())
    }

    /** A runtime that names no `set_kind`: the page is then ahead of the binary. */
    private fun runtimeWithoutSetKind(): File {
        val dump = File(fixtureDir(), "runtime-dump.txt").readText(StandardCharsets.UTF_8).substringAfter("\n")
        val registration = """{"name":"target.set_kind","api_type":"values","provider":"interpreter.api_definitions"},"""
        assertTrue(dump.contains(registration))
        return temp.newFile("runtime.json").apply { writeText(dump.replace(registration, ""), StandardCharsets.UTF_8) }
    }

    /** The registry the fixture needs: its two entries no page describes, and its kept value. */
    private fun registryOfTheFixture(unknownToRuntime: String = "[]"): File =
        temp.newFile("kept-${System.nanoTime()}.json").apply {
            writeText(
                """
                {
                  "entries": [{"reason": "kept for the tests", "names": ["target.set_targetdir", "target_end"]}],
                  "values": [{"reason": "the checker accepts it", "of": {"set_kind.kind": ["moduleonly"]}}],
                  "unknown_to_runtime": $unknownToRuntime
                }
                """.trimIndent(),
                StandardCharsets.UTF_8,
            )
        }

    @Test
    fun strictStopsForADocumentedApiTheBaselineRuntimeDoesNotName() {
        val fixture = fixtureDir()
        val outFile = File(temp.root, "out.json")
        val log = ByteArrayOutputStream()

        val exit = generate(
            fixture, outFile, log,
            strict = true, docsCommit = "1be02635", registry = registryOfTheFixture(), runtime = runtimeWithoutSetKind(),
        )

        assertEquals(1, exit)
        val output = log.toString(StandardCharsets.UTF_8)
        assertTrue(output, "documented API the runtime does not name, not registered: set_kind" in output)
        assertTrue(output, "documented, unknown to the runtime set_kind: NOT REGISTERED" in output)
    }

    @Test
    fun strictPassesOnceTheDriftToTheRuntimeIsRegistered() {
        val fixture = fixtureDir()
        val outFile = File(temp.root, "out.json")
        val log = ByteArrayOutputStream()
        val registry = registryOfTheFixture("""[{"reason": "ahead of the baseline", "names": ["set_kind"]}]""")

        val exit = generate(
            fixture, outFile, log,
            strict = true, docsCommit = "1be02635", registry = registry, runtime = runtimeWithoutSetKind(),
        )

        val output = log.toString(StandardCharsets.UTF_8)
        assertEquals(output, 0, exit)
        assertTrue(output, "documented, unknown to the runtime set_kind: ahead of the baseline" in output)
    }

    @Test
    fun strictStopsForADriftRegisteredThatTheRuntimeNamesAgain() {
        val fixture = fixtureDir()
        val outFile = File(temp.root, "out.json")
        val log = ByteArrayOutputStream()
        val registry = registryOfTheFixture("""[{"reason": "no drift any more", "names": ["add_files"]}]""")

        val exit = generate(fixture, outFile, log, strict = true, docsCommit = "1be02635", registry = registry)

        assertEquals(1, exit)
        val output = log.toString(StandardCharsets.UTF_8)
        assertTrue(output, "registration no longer needed: API add_files" in output)
    }

    private fun registry(entries: String = "[]", values: String = "[]"): File =
        temp.newFile("kept-${System.nanoTime()}.json").apply {
            writeText("{\"entries\": $entries, \"values\": $values}", StandardCharsets.UTF_8)
        }

    private fun generate(
        fixture: File,
        outFile: File,
        log: ByteArrayOutputStream = ByteArrayOutputStream(),
        strict: Boolean = false,
        docsCommit: String? = null,
        registry: File? = null,
        runtime: File = File(fixture, "runtime-dump.txt"),
    ): Int {
        val args = mutableListOf(
            "--docs=${File(fixture, "docs").absolutePath}",
            "--runtime=${runtime.absolutePath}",
            "--previous=${File(fixture, "previous.json").absolutePath}",
            "--out=${outFile.absolutePath}",
        )
        if (strict) args += "--strict"
        docsCommit?.let { args += "--docs-commit=$it" }
        registry?.let { args += "--kept-facts=${it.absolutePath}" }
        return run(args.toTypedArray(), PrintStream(log, true, StandardCharsets.UTF_8))
    }

    private fun fixtureDir(): File {
        val url = requireNotNull(javaClass.getResource("/fixture")) { "Missing /fixture resource" }
        return File(url.toURI())
    }

    private fun writeSinglePage(markdown: String): File {
        val root = temp.newFolder("docs-single")
        val pageDir = File(root, "docs/api/description").apply { mkdirs() }
        File(pageDir, "project-target.md").writeText(markdown + "\n", StandardCharsets.UTF_8)
        return root
    }
}
