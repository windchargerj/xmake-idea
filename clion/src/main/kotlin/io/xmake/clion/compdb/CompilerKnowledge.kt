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

package io.xmake.clion.compdb

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.utils.execute.createProcess
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap

private val Log = Logger.getInstance("io.xmake.clion.compdb.CompilerKnowledge")

/** Measures the predefined macros and system include directory of any compiler
 *  by running it with -E on a candidate file. The macros come from #ifdef
 *  blocks whose bodies print each macro's own value; the include directory
 *  comes from the #line directives that the preprocessor emits for the system
 *  header included at the top of the candidate file.
 *
 *  The measurement runs once per (executable, stamp, flags) and is cached. */
internal object CompilerKnowledge {

    /** The macros and language level of one compilation mode. */
    data class Language(val macros: Map<String, String>, val level: String?)

    /** Both compilation modes plus the discovered system include directory. */
    data class Measurement(
        val c: Language,
        val cpp: Language,
        val systemIncludeDir: File?,
    ) {
        companion object {
            val EMPTY = Measurement(Language(emptyMap(), null), Language(emptyMap(), null), null)
        }
    }

    fun measure(
        executable: File,
        flags: List<String>,
        host: ToolkitHost? = null,
        project: Project? = null,
        workingDirectory: String? = null,
        /** The executable in the build host's spelling; the File above cannot carry
         *  a POSIX path on Windows without normalizing its separators. */
        remoteExecutablePath: String? = null,
        measureCpp: Boolean = true,
    ): Measurement {
        // A local probe needs the executable on this machine; a remote one
        // runs on the build host, where the path is meaningful but the local
        // file system knows nothing of it. A Windows executable reached
        // through WSL drvfs runs natively here.
        val remote = host != null && host.type != ToolkitHostType.LOCAL &&
                (remoteExecutablePath != null || !isWindowsPath(executable.path))
        if (!remote && !Files.isRegularFile(executable.toPath())) return Measurement.EMPTY
        val stamp = if (remote) 0L
        else runCatching { Files.getLastModifiedTime(executable.toPath()).toMillis() }.getOrDefault(0L)
        val hostKey = host?.takeIf { it.type != ToolkitHostType.LOCAL }?.let { "${it.type}:${it.backendId}" } ?: "local"
        val key = "$hostKey:${remoteExecutablePath ?: executable.absolutePath}:$stamp:" +
            "${flags.joinToString(" ")}:$workingDirectory:$measureCpp"
        return cache.computeIfAbsent(key) { rawMeasure(executable, flags, host, project, workingDirectory, remoteExecutablePath, measureCpp) }
    }

    /** One raw -E invocation, capturing both the macro output and the #line
     *  paths in a single pass. */
    private class ProbeOutput(
        val macros: Map<String, String>,
        val includeDir: File?,
        val rawOutput: String,
    )

    /** The complete predefined macro table the compiler itself reports,
     *  or null when it exposes no dump. A fixed candidate list can never be
     *  complete — armclang reports over four hundred macros, far more than a
     *  list would know — so the table is the compiler's own. */
    private fun dumpMacros(
        executable: File,
        flags: List<String>,
        extension: String,
        host: ToolkitHost?,
        project: Project?,
        workingDirectory: String?,
        remoteExecutablePath: String?,
    ): Map<String, String>? {
        // GCC and clang dump the table with -dM; ARM Compiler 5 spells it
        // --list_macros. A compiler that knows neither returns no definitions,
        // and the candidate probe below still measures what it can.
        for (extra in listOf(listOf("-dM"), listOf("--list_macros"))) {
            val output = runOnce(executable, flags, extension, host, project, workingDirectory, remoteExecutablePath, extra, DUMP_SOURCE).rawOutput
            val dumped = parseDefineLines(output)
            if (dumped.isNotEmpty()) return dumped
        }
        return null
    }

    /** Object-like definitions from a macro dump, one per line. A function-like
     *  macro carries its parameter list in the name slot and is skipped: the
     *  workspace stores defines as name and value, which cannot express it. */
    private fun parseDefineLines(output: String): Map<String, String> {
        val macros = mutableMapOf<String, String>()
        for (line in output.lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith(DEFINE_PREFIX)) continue
            val body = trimmed.removePrefix(DEFINE_PREFIX).trimEnd()
            val space = body.indexOf(' ')
            val name = if (space < 0) body else body.substring(0, space)
            if (name.isEmpty() || '(' in name) continue
            macros[name] = if (space < 0) "" else body.substring(space + 1).trim()
        }
        return macros
    }

    private const val DEFINE_PREFIX = "#define "

    private fun rawMeasure(
        executable: File,
        flags: List<String>,
        host: ToolkitHost?,
        project: Project?,
        workingDirectory: String?,
        remoteExecutablePath: String?,
        measureCpp: Boolean,
    ): Measurement {
        var c = measureLanguage(executable, flags, ".c", host, project, workingDirectory, remoteExecutablePath)
        var cpp = if (measureCpp) {
            measureLanguage(executable, flags, ".cpp", host, project, workingDirectory, remoteExecutablePath)
        } else {
            ProbeOutput(emptyMap(), null, "")
        }
        // A project can carry flags the compiler rejects — xmake passes the
        // project archetype (--cpu arm) where armcc expects a device name. The
        // baseline measurement without flags still yields the version macros
        // and the include directory, so the editor keeps working.
        if (c.macros.isEmpty() && cpp.macros.isEmpty() && flags.isNotEmpty()) {
            Log.info("Knowledge probe rejected flags $flags; measuring the baseline")
            c = measureLanguage(executable, emptyList(), ".c", host, project, workingDirectory, remoteExecutablePath)
            if (measureCpp) {
                cpp = measureLanguage(executable, emptyList(), ".cpp", host, project, workingDirectory, remoteExecutablePath)
            }
        }
        val includeDir = c.includeDir ?: cpp.includeDir
        return Measurement(
            Language(c.macros, c.macros["__STDC_VERSION__"] ?: c.macros["__cplusplus"]),
            Language(cpp.macros, cpp.macros["__STDC_VERSION__"] ?: cpp.macros["__cplusplus"]),
            includeDir,
        )
    }

    /** The macro table plus the include directory of one language mode: the
     *  dump supplies the complete table, the marker probe the include
     *  directory, and a compiler that dumps nothing falls back to the
     *  candidate probe for both. */
    private fun measureLanguage(
        executable: File,
        flags: List<String>,
        extension: String,
        host: ToolkitHost?,
        project: Project?,
        workingDirectory: String?,
        remoteExecutablePath: String?,
    ): ProbeOutput {
        val probed = runOnce(executable, flags, extension, host, project, workingDirectory, remoteExecutablePath)
        val dumped = dumpMacros(executable, flags, extension, host, project, workingDirectory, remoteExecutablePath)
        return ProbeOutput(dumped ?: probed.macros, probed.includeDir, probed.rawOutput)
    }

    private fun runOnce(
        executable: File,
        flags: List<String>,
        extension: String,
        host: ToolkitHost?,
        project: Project?,
        workingDirectory: String?,
        remoteExecutablePath: String?,
        extraArgs: List<String> = emptyList(),
        source: String = PROBE_SOURCE,
    ): ProbeOutput {
        // A compiler on a remote build host — or a Linux binary inside WSL —
        // cannot run on this machine. The probe travels to that host as a
        // shell script and the output comes back through the process stream.
        if (host != null && host.type != ToolkitHostType.LOCAL &&
            (remoteExecutablePath != null || !isWindowsPath(executable.path))
        ) {
            val output = remoteProbe(
                remoteExecutablePath ?: executable.path,
                flags, source, extension, host, project, workingDirectory, extraArgs,
            )
                ?: return ProbeOutput(emptyMap(), null, "")
            return ProbeOutput(parseMacros(output), parseIncludeDir(output, verifyLocally = false), output)
        }
        val file = File.createTempFile("xmake-compiler-knowledge", extension)
        val captured = File.createTempFile("xmake-compiler-knowledge", ".out")
        try {
            file.writeText(source)
            val command = buildList {
                add(executable.absolutePath)
                addAll(flags)
                addAll(extraArgs)
                add("-E")
                add(file.absolutePath)
            }
            if (!runFor(command, captured, workingDirectory)) return ProbeOutput(emptyMap(), null, "")
            val output = runCatching { captured.readText() }.getOrDefault("")
            return ProbeOutput(parseMacros(output), parseIncludeDir(output, verifyLocally = true), output)
        } catch (e: Exception) {
            Log.debug("Knowledge measurement failed: ${e.message}")
            return ProbeOutput(emptyMap(), null, "")
        } finally {
            file.delete()
            captured.delete()
        }
    }

    /** Runs the probe on the build host through a shell: the source arrives
     *  as a here-document, the compiler runs where its path is meaningful,
     *  and stdout carries both the macro output and the #line paths back. */
    private fun remoteProbe(
        executablePath: String,
        flags: List<String>,
        source: String,
        extension: String,
        host: ToolkitHost,
        project: Project?,
        workingDirectory: String?,
        extraArgs: List<String> = emptyList(),
    ): String? = try {
        val probePath = "/tmp/xmake-knowledge-${System.nanoTime()}$extension"
        val invocation = buildList {
            add(shellQuote(executablePath))
            addAll(flags.map(::shellQuote))
            addAll(extraArgs.map(::shellQuote))
            add("-E")
            add(probePath)
        }.joinToString(" ")
        val script = buildString {
            appendLine("cat > $probePath <<'XMAKE_KNOWLEDGE_EOF'")
            appendLine(source)
            appendLine("XMAKE_KNOWLEDGE_EOF")
            // A relative include flag resolves against the build directory, exactly
            // as the real compilation runs; /tmp would silently drop it.
            if (workingDirectory != null) {
                appendLine("cd " + shellQuote(workingDirectory) + " || exit 1")
            }
            appendLine("$invocation 2>&1")
            appendLine("rc=" + '$' + "?")
            appendLine("rm -f $probePath")
            appendLine("exit " + '$' + "rc")
        }
        val command = GeneralCommandLine("sh").withParameters("-c", script)
        val process = command.createProcess(host, project, "/tmp")
        val reader = java.util.concurrent.CompletableFuture.supplyAsync {
            runCatching { process.inputStream.bufferedReader().readText() }.getOrDefault("")
        }
        if (process.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)) {
            val text = reader.get(10, java.util.concurrent.TimeUnit.SECONDS)
            if (process.exitValue() != 0) {
                // A probe that fails on the host leaves no header and no macro; the
                // reason has to be visible or the editor silently loses the dialect.
                Log.info(
                    "Remote knowledge probe exited with " + process.exitValue() + ": " +
                        text.lineSequence().take(4).joinToString(" | ").take(400),
                )
            }
            text
        } else {
            process.destroyForcibly()
            Log.info("Remote knowledge probe did not finish in time: $executablePath")
            null
        }
    } catch (e: Exception) {
        Log.debug("Remote knowledge probe failed: ${e.message}")
        null
    }

    internal fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun isWindowsPath(path: String): Boolean = WINDOWS_PATH.matches(path)

    private val WINDOWS_PATH = Regex("[A-Za-z]:[\\\\/].*")

    /** Runs a probe under a hard deadline. The output is captured through a
     *  file, never a stream read, and a compiler whose probe never exits is
     *  killed instead of blocking the workspace update. */
    private fun runFor(command: List<String>, output: File, workingDirectory: String?): Boolean = try {
        val directory = workingDirectory?.let(::File)?.takeIf { it.isDirectory }
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .redirectOutput(output)
            .apply { if (directory != null) directory(directory) }
            .start()
        if (process.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)) true
        else {
            process.destroyForcibly()
            Log.info("Knowledge probe did not finish in time: $command")
            false
        }
    } catch (e: Exception) {
        Log.debug("Knowledge probe did not run: ${e.message}")
        false
    }

    /** The candidate markers print as bare "P_NAME=VALUE" lines. */
    private fun parseMacros(output: String): Map<String, String> {
        val macros = mutableMapOf<String, String>()
        for (line in output.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("P_")) {
                val body = trimmed.removePrefix("P_")
                val eq = body.indexOf('=')
                if (eq >= 0) macros[body.substring(0, eq)] = body.substring(eq + 1).trim()
                else macros[body] = ""
            }
        }
        return macros
    }

    /** The preprocessor emits its line markers in two shapes: the GCC/clang
     *  form `# N "path"` and the EDG form `#line N "path"`. The path of the
     *  system header (stddef.h, included at the top of the probe file) points
     *  into the compiler's own include directory. Only markers naming
     *  stddef.h are used, so the probe file's own marker is never picked up
     *  regardless of how the compiler formats its path.
     *
     *  A path from a remote probe belongs to the build host: this machine
     *  cannot canonicalize or stat it, and canonicalizing a POSIX path here
     *  would rewrite it against the local drive layout, so it passes through
     *  verbatim. */
    private fun parseIncludeDir(output: String, verifyLocally: Boolean): File? {
        val regex = Regex("#(?:line\\s+)?\\s*\\d+\\s+\"(.+)stddef\\.h\"")
        val match = regex.find(output) ?: return null
        // The captured group is everything before "stddef.h" — it already is
        // the include directory, so no parentFile (which would strip a level).
        val dir = File(match.groupValues[1])
        if (!verifyLocally) return dir
        val canonical = runCatching { dir.canonicalFile }.getOrDefault(dir)
        return canonical.takeIf { it.isDirectory }
    }

    private val cache = ConcurrentHashMap<String, Measurement>()

    /** Candidates from every compiler family CLion might not know. */
    private val CANDIDATES = listOf(
        // ARM Compiler 5 identity and architecture profile; the core
        // selector macros are what a project's conditional code branches on
        "__ARMCC_VERSION", "__CC_ARM", "__arm", "__arm__",
        "__TARGET_ARCH_6S_M", "__TARGET_ARCH_7_M", "__TARGET_ARCH_7E_M",
        "__TARGET_ARCH_ARM", "__TARGET_ARCH_THUMB",
        "__TARGET_CPU_CORTEX_M0", "__TARGET_CPU_CORTEX_M1",
        "__TARGET_CPU_CORTEX_M3", "__TARGET_CPU_CORTEX_M4",
        "__TARGET_CPU_CORTEX_M7",
        "__TARGET_ARCH_AARCH32", "__TARGET_ARCH_A64",
        "__TARGET_FPU_SOFTVFP", "__TARGET_PROFILE_M", "__SOFTFP__",
        "__TARGET_FEATURE_HALFWORD", "__TARGET_FEATURE_THUMB",
        "__TARGET_FEATURE_MULTIPLY", "__TARGET_FEATURE_DSPMUL",
        "__TARGET_FEATURE_DOUBLEWORD", "__TARGET_FEATURE_DIVIDE",
        "__TARGET_FEATURE_UNALIGNED", "__TARGET_FEATURE_CLZ",
        "__TARGET_FEATURE_DMB", "__TARGET_FEATURE_EXTENSION_REGISTER_COUNT",
        "__APCS_INTERWORK", "__thumb", "__thumb__", "__t32__",
        // ARM architecture identity as clang-family compilers spell it
        "__ARM_ARCH", "__ARM_ARCH_PROFILE", "__ARM_ARCH_ISA_THUMB", "__ARM_ARCH_ISA_ARM",
        "__ARM_ARCH_6M__", "__ARM_ARCH_7M__", "__ARM_ARCH_7EM__",
        "__ARM_ARCH_8M_BASE__", "__ARM_ARCH_8M_MAIN__",
        "__ARM_FEATURE_DSP", "__ARM_FEATURE_FMA", "__ARM_FEATURE_SIMD32",
        "__ARM_FP", "__ARM_VFPV4__", "__ARM_PCS_VFP",
        // EDG frontend (armcc)
        "__EDG__", "__EDG_VERSION__", "__EDG_SIZE_TYPE__", "__EDG_PTRDIFF_TYPE__",
        // SDCC: identity, version and the port/model selectors its device
        // headers branch on.
        "__SDCC", "__SDCC_VERSION_MAJOR", "__SDCC_VERSION_MINOR", "__SDCC_VERSION_PATCH",
        "__SDCC_mcs51", "__SDCC_z80", "__SDCC_stm8",
        "__SDCC_MODEL_SMALL", "__SDCC_MODEL_LARGE",
        // Size and type layout
        "__sizeof_int", "__sizeof_long", "__sizeof_ptr",
        // Standard C and C++
        "__STDC__", "__STDC_VERSION__", "__STDC_HOSTED__",
        "__cplusplus", "__RTTI", "__EXCEPTIONS",
        // Family identification
        "__GNUC__", "__clang__", "_MSC_VER",
    )

    /** A bare translation unit for the macro dump: including a header would
     *  fold that header's own defines (its include guard, NULL) into the
     *  predefined table, and an injected include guard makes the engine skip
     *  the real header. */
    private const val DUMP_SOURCE = "/* predefined macro table */\n"

    /** Includes a system header first: the #line directive it generates points
     *  at the compiler's own include directory, discovered without any layout
     *  assumption. */
    private val PROBE_SOURCE = buildString {
        appendLine("#include <stddef.h>")
        appendLine()
        for (name in CANDIDATES) {
            appendLine("#ifdef $name")
            appendLine("P_$name=$name")
            appendLine("#endif")
        }
    }

}
