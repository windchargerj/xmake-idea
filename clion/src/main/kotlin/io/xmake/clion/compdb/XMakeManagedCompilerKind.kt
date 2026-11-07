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

import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.jetbrains.cidr.lang.CLanguageKind
import com.jetbrains.cidr.lang.OCLanguageKind
import com.jetbrains.cidr.lang.OCLanguageStandard
import com.jetbrains.cidr.lang.toolchains.CidrCompilerSwitches
import com.jetbrains.cidr.lang.toolchains.CidrSwitchBuilder
import com.jetbrains.cidr.lang.toolchains.CidrToolEnvironment
import com.jetbrains.cidr.lang.workspace.compiler.ClangCompilerKind
import com.jetbrains.cidr.lang.workspace.compiler.CompilerInfo
import com.jetbrains.cidr.lang.workspace.compiler.CompilerSpecificSwitchBuilder
import com.jetbrains.cidr.lang.workspace.compiler.FeatureParseUtil
import com.jetbrains.cidr.lang.workspace.compiler.OCCompiler
import com.jetbrains.cidr.lang.workspace.compiler.OCCompilerFeatures
import com.jetbrains.cidr.lang.workspace.compiler.OCCompilerKind
import com.jetbrains.cidr.lang.workspace.compiler.OCCompilerKindProvider
import com.jetbrains.cidr.lang.workspace.compiler.TempFilesPool
import com.jetbrains.cidr.lang.workspace.headerRoots.HeadersSearchPath
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.run.command.compileCommandsHost
import io.xmake.run.command.compileCommandsWorkingDirectory
import java.io.File

private val Log = Logger.getInstance("io.xmake.clion.compdb.XMakeManagedCompiler")

/** Admits this plugin's compiler kinds into the workspace through the public
 *  compilerKindProvider extension point. */
class XMakeCompilerKindProvider : OCCompilerKindProvider {
    override fun getCompilerKinds(): List<OCCompilerKind> =
        listOf(XMakeArmccCompilerKind, XMakeArmclangCompilerKind)
}

/** ARM Compiler 5 (armcc). An EDG frontend: it never defines __GNUC__, owns
 *  __weak/__forceinline/__declspec as keywords, spells its macro dump
 *  "--list_macros", selects the core with "--cpu" and C++ with "--cpp". Claimed
 *  by [XMakeCompilerResolver] for armcc executables. */
object XMakeArmccCompilerKind : OCCompilerKind {

    override fun getDisplayName() = "ARM Compiler 5 (armcc)"

    /** armcc selects C++ with an explicit switch, so a `.c` file compiled in
     *  C++ mode is parsed as C++; anything else keeps the extension default. */
    override fun resolveLanguage(arguments: List<String>): OCLanguageKind? =
        if (arguments.any { it.equals("--cpp", ignoreCase = true) }) CLanguageKind.CPP else null

    override fun getSwitchBuilder(builder: CidrSwitchBuilder) = XMakeArmccSwitchBuilder(builder)

    override fun getCompilerInstance(
        project: Project,
        cCompilerExecutable: File,
        cxxCompilerExecutable: File,
        environment: CidrToolEnvironment,
        tempFilesPool: TempFilesPool,
    ): OCCompiler = XMakeManagedCompiler(
        File(drvfsToWindows(cCompilerExecutable.path)),
        includeBaseDirectory(project),
        compileCommandsHost(project),
        project,
        CompilerFamily.ARMCC,
    )

    private fun readResolve(): Any = XMakeArmccCompilerKind
}

/** Arm Compiler 6 (armclang, and the armcl driver). A clang frontend: it
 *  defines __GNUC__, rejects __weak/__forceinline, dumps macros with "-dM",
 *  selects the core with "-mcpu" and the target with "--target". Claimed for
 *  armclang/armcl executables. */
object XMakeArmclangCompilerKind : OCCompilerKind {

    override fun getDisplayName() = "Arm Compiler 6 (armclang)"

    override fun resolveLanguage(arguments: List<String>): OCLanguageKind? {
        val lowered = arguments.map { it.lowercase() }
        val cpp = lowered.any { it == "-xc++" } ||
                lowered.windowed(2).any { it[0] == "-x" && it[1] == "c++" }
        return if (cpp) CLanguageKind.CPP else null
    }

    override fun getSwitchBuilder(builder: CidrSwitchBuilder) = XMakeArmclangSwitchBuilder(builder)

    override fun getCompilerInstance(
        project: Project,
        cCompilerExecutable: File,
        cxxCompilerExecutable: File,
        environment: CidrToolEnvironment,
        tempFilesPool: TempFilesPool,
    ): OCCompiler = XMakeManagedCompiler(
        File(drvfsToWindows(cCompilerExecutable.path)),
        includeBaseDirectory(project),
        compileCommandsHost(project),
        project,
        CompilerFamily.ARMCLANG,
    )

    private fun readResolve(): Any = XMakeArmclangCompilerKind
}

/** armcc switch spellings, verified against ARM Compiler 5.06: "-I<dir>",
 *  "-include <file>", "--via=<file>", "--cpp" for C++. It has no switch for
 *  dropping the default includes. */
class XMakeArmccSwitchBuilder(builder: CidrSwitchBuilder) :
    CompilerSpecificSwitchBuilder(builder) {

    override fun withIncludePath(path: String) = withSwitch("-I$path")
    override fun withSystemIncludePath(path: String) = withIncludePath(path)
    override fun withQuoteIncludePath(path: String) = withIncludePath(path)
    override fun withFrameworkSearchPath(path: String) = this
    override fun withSystemFrameworkSearchPath(path: String) = this
    override fun withNoStdInc() = this
    override fun withForceInclude(file: String): CompilerSpecificSwitchBuilder {
        withSwitch("-include")
        withSwitch(file)
        return this
    }
    override fun withMacro(name: String, value: String?) =
        withSwitch(if (value != null) "-D$name=$value" else "-D$name")
    override fun withMacro(name: String) = withSwitch("-D$name")
    override fun withUndefMacro(macro: String) = withSwitch("-U$macro")
    override fun withLanguageKind(kind: OCLanguageKind) =
        if (kind.isCpp) withSwitch("--cpp") else this
    override fun withLanguageStandard(standard: OCLanguageStandard) = this
    override fun withOptimizationLevel(level: Int) = withSwitch("-O$level")
    override fun withDebugInfo(level: Int) = withSwitch("-g")
    override fun withDisableOptimization() = withSwitch("-O0")
    override fun withSyntaxOnly() = this
    override fun withObjectFile(file: String) = withSwitch("-o$file")
    override fun withExecutable(file: String) = withSwitch("-o$file")
    override fun withResponseFile(file: String) = withSwitch("--via=$file")
}

/** armclang switch spellings: clang's "-nostdinc", "-include <file>", "@<file>"
 *  response files and "-x c++". Differences from armcc are measured, not
 *  guessed. */
class XMakeArmclangSwitchBuilder(builder: CidrSwitchBuilder) :
    CompilerSpecificSwitchBuilder(builder) {

    override fun withIncludePath(path: String) = withSwitch("-I$path")
    override fun withSystemIncludePath(path: String) = withIncludePath(path)
    override fun withQuoteIncludePath(path: String) = withIncludePath(path)
    override fun withFrameworkSearchPath(path: String) = this
    override fun withSystemFrameworkSearchPath(path: String) = this
    override fun withNoStdInc() = withSwitch("-nostdinc")
    override fun withForceInclude(file: String): CompilerSpecificSwitchBuilder {
        withSwitch("-include")
        withSwitch(file)
        return this
    }
    override fun withMacro(name: String, value: String?) =
        withSwitch(if (value != null) "-D$name=$value" else "-D$name")
    override fun withMacro(name: String) = withSwitch("-D$name")
    override fun withUndefMacro(macro: String) = withSwitch("-U$macro")
    override fun withLanguageKind(kind: OCLanguageKind): CompilerSpecificSwitchBuilder {
        if (!kind.isCpp) return this
        withSwitch("-x")
        withSwitch("c++")
        return this
    }
    override fun withLanguageStandard(standard: OCLanguageStandard) = this
    override fun withOptimizationLevel(level: Int) = withSwitch("-O$level")
    override fun withDebugInfo(level: Int) = withSwitch("-g")
    override fun withDisableOptimization() = withSwitch("-O0")
    override fun withSyntaxOnly() = withSwitch("-fsyntax-only")
    override fun withObjectFile(file: String) = withSwitch("-o$file")
    override fun withExecutable(file: String) = withSwitch("-o$file")
    override fun withResponseFile(file: String) = withSwitch("@$file")
}

/** The compiler families that share the measurement; the dialect, target and
 *  probe handling differ per frontend. */
private enum class CompilerFamily { ARMCC, ARMCLANG }

/** Formats the measured knowledge into the workspace contract. The knowledge
 *  is measured once by [CompilerKnowledge]; this class adds the dialect
 *  defines (non-standard keywords the engine would otherwise reject), the
 *  discovered include directory, and the platform-parsed features.
 *
 *  The compilation-database workspace stores the compile-commands arguments
 *  verbatim: a relative -I stays relative, and no engine layer resolves it, so
 *  a user include directory from xmake.lua would never be searched. The
 *  include flags are therefore re-read here and resolved against the
 *  directory the compile-commands entries run the compiler from. */
private class XMakeManagedCompiler(
    private val executable: File,
    private val workingDir: File?,
    private val host: ToolkitHost? = null,
    private val project: Project? = null,
    private val family: CompilerFamily,
) : OCCompiler {

    override fun collectInfo(
        kind: OCLanguageKind,
        switches: CidrCompilerSwitches,
    ): CompilerInfo = format(kind, switches)

    private fun format(
        kind: OCLanguageKind,
        switches: CidrCompilerSwitches,
    ): CompilerInfo {
        // Measured with the command's own include flags: a compiler may not
        // find its system headers without them, and a bare measurement would
        // come back empty — no macros, no dialect, no include directory. Each
        // directory carries its parent too, so a layout that nests the headers
        // one level below the root is still discovered. The cache in
        // CompilerKnowledge keys on the flags, so this stays one probe per
        // flag set.
        val arguments = switches.getList(CidrCompilerSwitches.Format.RAW)
        val userIncludeDirs = includeDirs(arguments, workingDir)
        val knowledge = CompilerKnowledge.measure(
            executable,
            probeFlags(arguments, userIncludeDirs),
            host,
            project,
        )
        val language = if (kind.isCpp) knowledge.cpp else knowledge.c
        val defines = language.macros.map { (name, value) ->
            // The workspace macro parser drops a define whose name runs to the
            // end of the line, so the trailing space stays.
            "#define $name $value"
        } + family.dialectDefines()
        // A compilation searches its own -I directories before the compiler's
        // built-in directory, and the kinds carry that order (USER, then
        // BUILTIN last). Within one kind the order is not preserved, so the
        // kinds are what keep a project header (src/math.h) from being
        // shadowed by a same-named C library header in the discovered
        // directory.
        val systemIncludeDir = knowledge.systemIncludeDir
            ?.takeIf { it !in userIncludeDirs }
            ?.let { listOf(HeadersSearchPath.builtInIncludes(it)) }
            ?: emptyList()
        val searchPaths = userIncludeDirs.map { HeadersSearchPath.userIncludes(it) } + systemIncludeDir
        // The workspace conversion drops a toolset that carries no language
        // standard; the level is what the compiler itself reports. The insight
        // target names the architecture the compiler builds for, so the engine
        // does not parse ARM headers in a host triple (a 64-bit host size_t
        // clashes with the 32-bit typedefs the ARM headers declare).
        val features = mutableMapOf<OCCompilerFeatures.Type<*>, Any>()
        // The platform's own parser turns the measured macro table into the
        // standard feature set: the language standard plus the C/C++ capability
        // gates (constexpr, structured bindings, …) and the GCC size macros.
        // The IAR kind feeds the same parser with its macro dump, which is why
        // a C++17 embedded compiler still gets correct C++17 parsing here.
        val featureSink = java.util.function.BiConsumer<OCCompilerFeatures.Type<*>, Any> { type, value ->
            features[type] = value
        }
        runCatching { FeatureParseUtil.collectStandardFeatures(language.macros, featureSink) }
            .onFailure { Log.warn("Could not parse the standard compiler features", it) }
        runCatching { FeatureParseUtil.collectGccSizes(language.macros, featureSink) }
            .onFailure { Log.warn("Could not parse the compiler type sizes", it) }
        // ARM Compiler 5 spells its sizes without the GCC __SIZEOF_* name.
        ac5TypeSizes(language.macros).forEach { (type, size) -> features[type] = size }
        // The language standard is mandatory: a toolset without one is dropped
        // by the workspace conversion.
        if (OCCompilerFeatures.LANGUAGE_STANDARD !in features) {
            features[OCCompilerFeatures.LANGUAGE_STANDARD] =
                mapLevel(language.level, kind.isCpp) as Any
        }
        // Both frontends build for the ARM bare-metal triple.
        features[OCCompilerFeatures.CLANG_TARGET] = "arm-none-eabi"
        // armcc is an EDG frontend that never defines __GNUC__: the dialect
        // host kind is declared through the feature channel, not through an
        // injected __GNUC__ macro, which would flip every "#ifdef __GNUC__"
        // branch in user code and vendor headers to a path the real compiler
        // does not take. armclang defines __GNUC__ itself, so it needs no
        // declaration.
        if (family == CompilerFamily.ARMCC) {
            features[OCCompilerFeatures.HostCompilerKind.HOST_COMPILER_KIND] = ClangCompilerKind
        }
        return CompilerInfo(
            switches,
            defines,
            features,
            searchPaths,
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            0,
            emptyList(),
        )
    }

    /** The flags the knowledge probe runs with: the command's include
     *  directories plus their parents, and the flags that decide which macros
     *  the compiler predefines. Dropping them would measure the compiler's
     *  default configuration instead of the command's: armclang without
     *  "-mcpu=cortex-m7" reports "__ARM_ARCH 4" and no "__ARM_ARCH_7EM__", and
     *  without "-std=c99" it reports C17. The identity flags are also what a
     *  compiler refuses to run without — armcc fails preprocessing with
     *  "C9912E: No --cpu selected" and armclang with "no target architecture
     *  given". armclang falls back to the insight target when the command
     *  carries none. */
    private fun probeFlags(arguments: List<String>, dirs: List<File>): List<String> {
        val preprocessor = mutableListOf<String>()
        var index = 0
        while (index < arguments.size) {
            val argument = arguments[index++]
            when {
                argument in probeValueFlags && index < arguments.size -> {
                    preprocessor += argument
                    preprocessor += arguments[index++]
                }
                argument in probeStandaloneFlags -> preprocessor += argument
                probeFlagPrefixes.any { argument.startsWith(it) } -> preprocessor += argument
                else -> {}
            }
        }
        if (family == CompilerFamily.ARMCLANG && preprocessor.none { it.startsWith("--target") }) {
            // The ARM Compiler 6 drivers refuse running without a target; the
            // canonical spelling (the short one armclang normalizes with a warning).
            preprocessor += "--target=arm-arm-none-eabi"
        }
        return includeFlagTokens(dirs) + preprocessor
    }

    /** Flags that change the predefined macro table and can be replayed on a
     *  preprocessing run: the target, the architecture, and the language
     *  standard. Output, dependency and warning flags are deliberately left
     *  out — "-o" would redirect the probe output away from the captured
     *  stdout. */
    private val probeValueFlags = setOf(
        "--cpu", "--target", "--fpu", "--apcs",
        "-std", "--std", "-mcpu", "-march", "-mfpu", "-mfloat-abi",
    )

    private val probeStandaloneFlags = setOf(
        "-mthumb", "-marm", "-mbig-endian", "-mlittle-endian",
        "-c99", "--c99", "-c90", "--c90", "-cpp", "--cpp",
    )

    private val probeFlagPrefixes = listOf(
        "-std=", "--std=", "--std-",
        "-mcpu=", "-march=", "-mfpu=", "-mfloat-abi=",
        "--target=", "--cpu=", "--fpu=", "--apcs=",
    )

    /** The include flags the knowledge probe runs with: every include
     *  directory of the command plus its parent, as -I tokens. */
    private fun includeFlagTokens(dirs: List<File>): List<String> = dirs
        .flatMap { dir ->
            buildList {
                add("-I${dir.absolutePath}")
                dir.parentFile?.let { add("-I${it.absolutePath}") }
            }
        }
        .distinct()

    private fun includeDirs(arguments: List<String>, workingDir: File?): List<File> {
        val raw = mutableListOf<String>()
        var index = 0
        while (index < arguments.size) {
            val argument = arguments[index++]
            when {
                argument == "-I" || argument == "-J" || argument == "-isystem" || argument == "-iquote" ->
                    if (index < arguments.size) raw += arguments[index++]
                argument.startsWith("-I") || argument.startsWith("-J") ->
                    raw += argument.substring(2)
                argument.startsWith("-isystem") -> raw += argument.removePrefix("-isystem")
                else -> {}
            }
        }
        return raw.asSequence()
            .map(::drvfsToWindows)
            .mapNotNull { path ->
                // Relative include paths resolve against the directory the
                // compile command runs from, like the compilation itself.
                val file = if (File(path).isAbsolute) File(path)
                else workingDir?.let { File(it, path) } ?: return@mapNotNull null
                runCatching { file.canonicalFile }.getOrDefault(file)
            }
            .filter { it.isDirectory }
            .distinct()
            .toList()
    }

    /** ARM Compiler 5 reports its type sizes as __sizeof_int, __sizeof_long
     *  and __sizeof_ptr rather than the GCC __SIZEOF_* spelling the platform
     *  parser knows. */
    private fun ac5TypeSizes(macros: Map<String, String>): Map<OCCompilerFeatures.Type<*>, Short> {
        val sizes = mutableMapOf<OCCompilerFeatures.Type<*>, Short>()
        fun put(macro: String, type: OCCompilerFeatures.TypeSize) {
            macros[macro]?.trim()?.toShortOrNull()?.let { sizes[type] = it }
        }
        put("__sizeof_int", OCCompilerFeatures.TypeSize.INT)
        put("__sizeof_long", OCCompilerFeatures.TypeSize.LONG)
        put("__sizeof_ptr", OCCompilerFeatures.TypeSize.POINTER)
        return sizes
    }

    /** Maps the compiler-reported language level to a workspace standard. A
     *  coarse map here would report a C++17 compiler as C++03 and change how
     *  the engine parses its headers, so every level the platform names is
     *  mapped; the fallback keeps the historical default for compilers that
     *  report no level at all. */
    private fun mapLevel(level: String?, isCpp: Boolean): OCLanguageStandard =
        if (isCpp) {
            when (level) {
                "201103L" -> OCLanguageStandard.CPP11
                "201402L" -> OCLanguageStandard.CPP14
                "201703L" -> OCLanguageStandard.CPP17
                "202002L" -> OCLanguageStandard.CPP20
                "202302L" -> OCLanguageStandard.CPP23
                else -> OCLanguageStandard.CPP03
            }
        } else {
            when (level) {
                "199409L" -> OCLanguageStandard.ISO9899
                "201112L" -> OCLanguageStandard.C11
                "201710L" -> OCLanguageStandard.C17
                "202311L" -> OCLanguageStandard.C23
                else -> OCLanguageStandard.C99
            }
        }
}

/** The family-specific dialect keywords, declared as macros that expand to
 *  nothing, so the engine's lexer stops rejecting the compiler's own headers
 *  and user code. The IAR kind uses the same technique for its extended
 *  keywords. AC5 owns these as non-standard keywords; AC6 is a clang and
 *  rejects them. */
private fun CompilerFamily.dialectDefines(): List<String> = when (this) {
    CompilerFamily.ARMCC -> listOf(
        "#define __declspec(x)",
        "#define __weak",
        "#define __forceinline",
    )
    CompilerFamily.ARMCLANG -> emptyList()
}

/** The directory the compile-commands entries run the compiler from, which a
 *  relative include path resolves against. Falls back to the project root for
 *  a manually linked compilation database without a usable entry. A WSL
 *  build writes this in drvfs spelling; the translation lets every local
 *  File operation work. */
private fun includeBaseDirectory(project: Project): File? =
    compileCommandsWorkingDirectory(project)?.let { File(drvfsToWindows(it)) }
        ?: project.basePath?.let(::File)

/** Translates a WSL drvfs path to its Windows equivalent; every other
 *  spelling passes through unchanged. A Windows compiler visible from WSL
 *  appears under /mnt/<drive>/..., and running it locally in its Windows
 *  spelling is its native mode. */
internal fun drvfsToWindows(path: String): String {
    val match = WSL_DRVFS.matchEntire(path) ?: return path
    val drive = match.groupValues[1].uppercase()
    val rest = match.groupValues[2].replace('/', '\\')
    return "$drive:\\$rest"
}

private val WSL_DRVFS = Regex("/mnt/([a-z])/(.+)")
