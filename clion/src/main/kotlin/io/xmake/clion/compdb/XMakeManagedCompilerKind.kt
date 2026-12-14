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
import com.jetbrains.cidr.lang.workspace.compiler.OCCompilerId
import com.jetbrains.cidr.lang.workspace.compiler.OCCompilerKindProvider
import com.jetbrains.cidr.lang.workspace.compiler.OCOptionsFilter
import com.jetbrains.cidr.lang.workspace.compiler.OCOptionsFilteringCapable
import com.jetbrains.cidr.lang.workspace.compiler.TempFilesPool
import com.jetbrains.cidr.lang.workspace.headerRoots.HeadersSearchPath
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.utils.path.drvfsToWindows
import io.xmake.run.command.compileCommandsContext
import io.xmake.run.command.projectModelToolkit
import java.io.File

private val Log = Logger.getInstance("io.xmake.clion.compdb.XMakeManagedCompiler")

/** armcc's --using_std makes std names visible once standard headers are
 *  included. A parser-only preinclude with an empty forward declaration and a
 *  using-directive reproduces that lookup without forcing a standard header
 *  into every translation unit. */
private val ARMCC_USING_STD_HEADER: File? by lazy {
    runCatching {
        File.createTempFile("xmake-armcc-using-std", ".h").apply {
            writeText("namespace std {}\nusing namespace std;\n")
            deleteOnExit()
        }
    }.onFailure {
        Log.warn("Could not create the armcc --using_std preinclude", it)
    }.getOrNull()
}

/** Admits this plugin's compiler kinds into the workspace through the public
 *  compilerKindProvider extension point. */
class XMakeCompilerKindProvider : OCCompilerKindProvider {
    override fun getCompilerKinds(): List<OCCompilerKind> =
        listOf(XMakeArmccCompilerKind, XMakeArmclangCompilerKind, XMakeSdccCompilerKind)
}

/** ARM Compiler 5 (armcc). An EDG frontend: it never defines __GNUC__, owns
 *  __weak/__forceinline/__declspec as keywords, spells its macro dump
 *  "--list_macros", selects the core with "--cpu" and C++ with "--cpp". Claimed
 *  by [XMakeCompilerResolver] for armcc executables. */
object XMakeArmccCompilerKind : OCCompilerKind {

    /** Stable workspace-storage id; the interface default logs an error and falls back to the class name. */
    override fun getId() = OCCompilerId("xmake.armcc")

    override fun getDisplayName() = "ARM Compiler 5 (armcc)"

    /** armcc selects C++ with an explicit switch; C++11 and the old
     *  single-dash spellings force it too. A file whose extension says C
     *  keeps that default unless one of these switches is present. */
    override fun resolveLanguage(arguments: List<String>): OCLanguageKind? =
        if (arguments.any {
                it.equals("--cpp", ignoreCase = true) ||
                        it.equals("-cpp", ignoreCase = true) ||
                        it.equals("--cpp11", ignoreCase = true) ||
                        it.equals("-cpp11", ignoreCase = true)
            }) CLanguageKind.CPP else null

    override fun getSwitchBuilder(builder: CidrSwitchBuilder) = XMakeArmccSwitchBuilder(builder)

    override fun getCompilerInstance(
        project: Project,
        cCompilerExecutable: File,
        cxxCompilerExecutable: File,
        environment: CidrToolEnvironment,
        tempFilesPool: TempFilesPool,
    ): OCCompiler {
        val host = compilerHost(project)
        return XMakeManagedCompiler(
            File(drvfsToWindows(cCompilerExecutable.path)),
            includeBaseDirectory(project),
            host,
            project,
            CompilerFamily.ARMCC,
            compilerWorkingDirectory(project),
            hostExecutablePath(cCompilerExecutable, host),
        )
    }

    private fun readResolve(): Any = XMakeArmccCompilerKind
}

/** Arm Compiler 6 (armclang, and the armcl driver). A clang frontend: it
 *  defines __GNUC__, rejects __weak/__forceinline, dumps macros with "-dM",
 *  selects the core with "-mcpu" and the target with "--target". Claimed for
 *  armclang/armcl executables. */
object XMakeArmclangCompilerKind : OCCompilerKind {

    override fun getId() = OCCompilerId("xmake.armclang")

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
    ): OCCompiler {
        val host = compilerHost(project)
        return XMakeManagedCompiler(
            File(drvfsToWindows(cCompilerExecutable.path)),
            includeBaseDirectory(project),
            host,
            project,
            CompilerFamily.ARMCLANG,
            compilerWorkingDirectory(project),
            hostExecutablePath(cCompilerExecutable, host),
        )
    }

    private fun readResolve(): Any = XMakeArmclangCompilerKind
}

/** SDCC, the retargetable 8051/Z80/STM8 compiler. Claimed for sdcc
 *  executables. */
object XMakeSdccCompilerKind : OCCompilerKind {

    override fun getId() = OCCompilerId("xmake.sdcc")

    override fun getDisplayName() = "SDCC"

    override fun resolveLanguage(arguments: List<String>): OCLanguageKind? = null

    override fun getSwitchBuilder(builder: CidrSwitchBuilder) = XMakeSdccSwitchBuilder(builder)

    override fun getCompilerInstance(
        project: Project,
        cCompilerExecutable: File,
        cxxCompilerExecutable: File,
        environment: CidrToolEnvironment,
        tempFilesPool: TempFilesPool,
    ): OCCompiler {
        val host = compilerHost(project)
        return XMakeManagedCompiler(
            File(drvfsToWindows(cCompilerExecutable.path)),
            includeBaseDirectory(project),
            host,
            project,
            CompilerFamily.SDCC,
            compilerWorkingDirectory(project),
            hostExecutablePath(cCompilerExecutable, host),
        )
    }

    private fun readResolve(): Any = XMakeSdccCompilerKind
}

/** armcc switch spellings, verified against ARM Compiler 5.06: "-I<dir>",
 *  "--preinclude=<file>", "--via=<file>", "--c90"/"--c99", "--cpp" for C++.
 *  It has no switch for dropping the default includes. */
class XMakeArmccSwitchBuilder(builder: CidrSwitchBuilder) :
    CompilerSpecificSwitchBuilder(builder) {

    override fun withIncludePath(path: String) = withSwitch("-I$path")
    override fun withSystemIncludePath(path: String) = withIncludePath(path)
    override fun withQuoteIncludePath(path: String) = withIncludePath(path)
    override fun withFrameworkSearchPath(path: String) = this
    override fun withSystemFrameworkSearchPath(path: String) = this
    override fun withNoStdInc() = this
    override fun withForceInclude(file: String) = withSwitch("--preinclude=$file")
    override fun withMacro(name: String, value: String?) =
        withSwitch(if (value != null) "-D$name=$value" else "-D$name")
    override fun withMacro(name: String) = withSwitch("-D$name")
    override fun withUndefMacro(macro: String) = withSwitch("-U$macro")
    override fun withLanguageKind(kind: OCLanguageKind) =
        if (kind.isCpp) withSwitch("--cpp") else this
    // AC5 knows C90, C99 and C++11; newer C levels fall back to C99 and newer
    // C++ levels add no switch, so the level is whatever the command selects.
    override fun withLanguageStandard(standard: OCLanguageStandard) = when (standard) {
        OCLanguageStandard.C89, OCLanguageStandard.ISO9899 -> withSwitch("--c90")
        OCLanguageStandard.GNU_C89 -> withGnu("--c90")
        OCLanguageStandard.C99, OCLanguageStandard.C11,
        OCLanguageStandard.C17, OCLanguageStandard.C23,
        -> withSwitch("--c99")
        OCLanguageStandard.GNU_C99, OCLanguageStandard.GNU_C11,
        OCLanguageStandard.GNU_C17, OCLanguageStandard.GNU_C23,
        -> withGnu("--c99")
        OCLanguageStandard.CPP11 -> withSwitch("--cpp11")
        OCLanguageStandard.GNU_CPP11 -> withGnu("--cpp11")
        else -> this
    }

    /** AC5 has no separate GNU language level: GNU standards are C90/C99/C++11
     *  with --gnu, which is what makes the compiler define __GNUC__ and accept
     *  the GNU extensions the parser already handles. */
    private fun withGnu(level: String): XMakeArmccSwitchBuilder {
        withSwitch(level)
        withSwitch("--gnu")
        return this
    }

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
    override fun withLanguageStandard(standard: OCLanguageStandard) = when (standard) {
        OCLanguageStandard.C89, OCLanguageStandard.ISO9899 -> withSwitch("-std=c89")
        OCLanguageStandard.GNU_C89 -> withSwitch("-std=gnu89")
        OCLanguageStandard.C99 -> withSwitch("-std=c99")
        OCLanguageStandard.GNU_C99 -> withSwitch("-std=gnu99")
        OCLanguageStandard.C11 -> withSwitch("-std=c11")
        OCLanguageStandard.GNU_C11 -> withSwitch("-std=gnu11")
        OCLanguageStandard.C17 -> withSwitch("-std=c17")
        OCLanguageStandard.GNU_C17 -> withSwitch("-std=gnu17")
        OCLanguageStandard.C23 -> withSwitch("-std=c23")
        OCLanguageStandard.GNU_C23 -> withSwitch("-std=gnu23")
        OCLanguageStandard.CPP98 -> withSwitch("-std=c++98")
        OCLanguageStandard.GNU_CPP98 -> withSwitch("-std=gnu++98")
        OCLanguageStandard.CPP03 -> withSwitch("-std=c++03")
        OCLanguageStandard.GNU_CPP03 -> withSwitch("-std=gnu++03")
        OCLanguageStandard.CPP11 -> withSwitch("-std=c++11")
        OCLanguageStandard.GNU_CPP11 -> withSwitch("-std=gnu++11")
        OCLanguageStandard.CPP14 -> withSwitch("-std=c++14")
        OCLanguageStandard.GNU_CPP14 -> withSwitch("-std=gnu++14")
        OCLanguageStandard.CPP17 -> withSwitch("-std=c++17")
        OCLanguageStandard.GNU_CPP17 -> withSwitch("-std=gnu++17")
        OCLanguageStandard.CPP20 -> withSwitch("-std=c++20")
        OCLanguageStandard.GNU_CPP20 -> withSwitch("-std=gnu++20")
        OCLanguageStandard.CPP23 -> withSwitch("-std=c++23")
        OCLanguageStandard.GNU_CPP23 -> withSwitch("-std=gnu++23")
        else -> this
    }
    override fun withOptimizationLevel(level: Int) = withSwitch("-O$level")
    override fun withDebugInfo(level: Int) = withSwitch("-g")
    override fun withDisableOptimization() = withSwitch("-O0")
    override fun withSyntaxOnly() = withSwitch("-fsyntax-only")
    override fun withObjectFile(file: String) = withSwitch("-o$file")
    override fun withExecutable(file: String) = withSwitch("-o$file")
    override fun withResponseFile(file: String) = withSwitch("@$file")
}

/** SDCC flags, verified against SDCC 4.6: "-I<dir>", "-D", "-U", "-o<file>",
 *  "--std-c99"/"--std-c11", "--debug", "--opt-code-speed". */
class XMakeSdccSwitchBuilder(builder: CidrSwitchBuilder) :
    CompilerSpecificSwitchBuilder(builder) {

    override fun withIncludePath(path: String) = withSwitch("-I$path")
    override fun withSystemIncludePath(path: String) = withIncludePath(path)
    override fun withQuoteIncludePath(path: String) = withIncludePath(path)
    override fun withFrameworkSearchPath(path: String) = this
    override fun withSystemFrameworkSearchPath(path: String) = this
    override fun withNoStdInc() = withSwitch("--nostdinc")
    override fun withForceInclude(file: String) = withSwitch("--include=$file")
    override fun withMacro(name: String, value: String?) =
        withSwitch(if (value != null) "-D$name=$value" else "-D$name")
    override fun withMacro(name: String) = withSwitch("-D$name")
    override fun withUndefMacro(macro: String) = withSwitch("-U$macro")
    override fun withLanguageKind(kind: OCLanguageKind) = this
    override fun withLanguageStandard(standard: OCLanguageStandard) = when (standard) {
        OCLanguageStandard.C89, OCLanguageStandard.ISO9899 -> withSwitch("--std-c89")
        OCLanguageStandard.GNU_C89 -> withSwitch("--std-sdcc89")
        OCLanguageStandard.C99 -> withSwitch("--std-c99")
        OCLanguageStandard.GNU_C99 -> withSwitch("--std-sdcc99")
        OCLanguageStandard.C11 -> withSwitch("--std-c11")
        OCLanguageStandard.GNU_C11 -> withSwitch("--std-sdcc11")
        OCLanguageStandard.C17 -> withSwitch("--std-c17")
        OCLanguageStandard.GNU_C17 -> withSwitch("--std-sdcc17")
        OCLanguageStandard.C23 -> withSwitch("--std-c23")
        OCLanguageStandard.GNU_C23 -> withSwitch("--std-sdcc23")
        else -> withSwitch("--std-c99")
    }
    override fun withOptimizationLevel(level: Int) =
        if (level > 0) withSwitch("--opt-code-speed") else this
    override fun withDebugInfo(level: Int) = withSwitch("--debug")
    override fun withDisableOptimization() = this
    override fun withSyntaxOnly() = withSwitch("--syntax-only")
    override fun withObjectFile(file: String) = withSwitch("-o$file")
    override fun withExecutable(file: String) = withSwitch("-o$file")
    override fun withResponseFile(file: String) = this
}

/** The compiler families that share the measurement; the dialect, target and
 *  probe handling differ per frontend. */
private enum class CompilerFamily { ARMCC, ARMCLANG, SDCC }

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
    /** The compile directory in the build host's spelling; the probe runs there so
     *  relative include flags resolve exactly as the real build resolves them. */
    private val workingDirectoryPath: String? = null,
    /** The executable in the build host's spelling; null for a local compiler. */
    private val remoteExecutablePath: String? = null,
) : OCCompiler, OCOptionsFilteringCapable {

    /** The parser switches include flags the real compilers do not accept
     *  (--target, -mfpu, -mfloat-abi, -fshort-*, -include). CLion's compile-file
     *  action builds its command from the same CompilerInfo switches; this
     *  filter drops the parser-only ones so that action still invokes the
     *  compiler with flags it understands. armclang receives no parser-only
     *  switches, so its user flags are left untouched. */
    override fun createOptionsFilter(skipOptions: Set<String>): OCOptionsFilter =
        object : OCOptionsFilter {
            override fun isSwitch(parameter: String): Boolean = parameter.startsWith("-")

            override fun apply(parameter: String, nextParameter: String?): OCOptionsFilter.Result {
                if (family == CompilerFamily.ARMCLANG) return OCOptionsFilter.Result.KEEP
                val name = parameter.substringBefore('=')
                return when {
                    name in PARSER_ONLY_VALUE_SWITCHES -> OCOptionsFilter.Result.SKIP_WITH_VALUE
                    name in PARSER_ONLY_SWITCHES ||
                            PARSER_ONLY_PREFIXES.any { parameter.startsWith(it) } ->
                        OCOptionsFilter.Result.SKIP
                    else -> OCOptionsFilter.Result.KEEP
                }
            }
        }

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
        // A compiler on a build host has no local file system to canonicalize or
        // stat the include directories against; the probe runs there, so the
        // command's own relative -I flags stay and resolve from the build directory.
        val remote = host != null && host.type != ToolkitHostType.LOCAL &&
                (remoteExecutablePath != null || !WINDOWS_ABSOLUTE_PATH.matches(executable.path))
        val userIncludeDirs = if (remote) {
            hostIncludeDirs(arguments, workingDirectoryPath)
        } else {
            includeDirs(arguments, workingDir)
        }
        // The remote probe runs in the build directory and replays the command's own
        // relative include flags; the absolute directories above are what the editor
        // receives as header search paths.
        val probeIncludeDirs = if (remote) emptyList() else userIncludeDirs
        val knowledge = CompilerKnowledge.measure(
            executable,
            probeFlags(arguments, probeIncludeDirs, keepIncludeFlags = remote),
            host,
            project,
            workingDirectoryPath,
            remoteExecutablePath,
            measureCpp = family != CompilerFamily.SDCC,
        )
        if (remote && knowledge.c.macros.isEmpty() && knowledge.cpp.macros.isEmpty()) {
            Log.info(
                "Remote compiler knowledge is empty for " + executable.path +
                    " (host=" + host?.type + ", directory=" + workingDirectoryPath + ")",
            )
        }
        val language = if (kind.isCpp) knowledge.cpp else knowledge.c
        val sdccPort = if (family == CompilerFamily.SDCC) sdccPortOf(arguments) else null
        val defines = language.macros.map { (name, value) ->
            // The workspace macro parser drops a define whose name runs to the
            // end of the line, so the trailing space stays.
            "#define $name $value"
        } + family.dialectDefines(sdccPort)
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
        // armcc's --cpu selects the core but is not a clang flag, so the engine
        // would otherwise infer the oldest ARM triple from __arm__. Map it to
        // the real Thumb/Cortex-M triple. SDCC's mcs51 port has no clang
        // target, so the parser uses AVR, the 16-bit target JetBrains uses for
        // SDCC in its own custom-compiler examples: int=2, long=4, double=4,
        // pointer=2. The real 8051 generic pointer is 3 bytes and big-endian,
        // which no clang target can express.
        val armCpu = if (family == CompilerFamily.ARMCC) armCpuOf(arguments) else null
        features[OCCompilerFeatures.CLANG_TARGET] = when {
            family == CompilerFamily.SDCC -> "avr"
            armCpu != null -> armCpu.triple
            else -> "arm-none-eabi"
        }
        // armcc never defines __GNUC__ or __clang__: the dialect host kind is
        // declared through the feature channel instead of injecting a macro
        // that would flip every "#ifdef __GNUC__" branch. armclang defines both
        // itself, so it needs no declaration.
        if (family == CompilerFamily.ARMCC) {
            features[OCCompilerFeatures.HostCompilerKind.HOST_COMPILER_KIND] = ClangCompilerKind
        }
        // SDCC reports only the float sizes; the integer model belongs to the
        // port. The feature map carries the port's real widths (3-byte pointer
        // on mcs51) for consumers that read it; the parser itself follows the
        // AVR target above, whose pointer is 2 bytes.
        if (family == CompilerFamily.SDCC) {
            features[OCCompilerFeatures.TypeSize.INT] = 2.toShort()
            features[OCCompilerFeatures.TypeSize.SHORT] = 2.toShort()
            features[OCCompilerFeatures.TypeSize.LONG] = 4.toShort()
            features[OCCompilerFeatures.TypeSize.POINTER] =
                if (sdccPort == "mcs51") 3.toShort() else 2.toShort()
            features[OCCompilerFeatures.TypeSize.DOUBLE] = 4.toShort()
        }
        // 8051 code is freestanding: a non-int main is what the vendor runtime
        // declares, and clangd rejects it in hosted mode. sdcc itself ignores
        // the switch with a warning, and the syntax probe builds its own
        // command from curated flags anyway.
        //
        // The target also has to be spelled out on the command: for an explicit
        // compile command the engine infers the triple from the driver and the
        // command line; armcc's --cpu and sdcc's -mmcs51 are not clang flags,
        // so the mapped triple is passed explicitly. These switches also feed
        // CLion's compile-file action, where both drivers ignore the extra
        // flags with a warning; the xmake build keeps the artifact's own
        // command line.
        //
        // clangd's driver defines its own __GNUC__/__clang__ identity (and the
        // AVR identity macros for the AVR target). Undefine them so conditional
        // code takes the branches the real compiler takes; armclang really is
        // a clang and keeps them. The measured table re-adds the GNU identity
        // for armcc --gnu, which genuinely defines __GNUC__ and its version
        // macros.
        val preincludes =
            if (family == CompilerFamily.ARMCLANG) emptyList() else preincludeSwitches(arguments)
        val effectiveSwitches = when (family) {
            CompilerFamily.ARMCC -> CidrCompilerSwitches(
                switches.getList(CidrCompilerSwitches.Format.RAW) +
                        ARMCC_FORGED_MACROS.map { "-U$it" } +
                        COMPILER_IDENTITY_UNDEFINES +
                        armccLanguageFlags(arguments, kind.isCpp) +
                        (armCpu?.parserFlags ?: emptyList()) +
                        preincludes +
                        listOfNotNull(armCpu?.let { "--target=${it.triple}" }),
            )
            CompilerFamily.SDCC -> CidrCompilerSwitches(
                switches.getList(CidrCompilerSwitches.Format.RAW) +
                        preincludes +
                        listOf("-ffreestanding", "--target=avr") +
                        COMPILER_IDENTITY_UNDEFINES +
                        listOf(
                            "-U__AVR__",
                            "-U__AVR_ARCH__",
                            "-U__AVR_2_BYTE_PC__",
                        ),
            )
            CompilerFamily.ARMCLANG -> switches
        }
        return CompilerInfo(
            effectiveSwitches,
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

    /** The parser switches for armcc's language options. AC5 defaults to
     *  unsigned char, the smallest enum type, 16-bit wchar_t, no exceptions,
     *  and RTTI on; --using_std needs a parser-only preinclude. */
    private fun armccLanguageFlags(arguments: List<String>, cpp: Boolean): List<String> = buildList {
        add(if ("--enum_is_int" in arguments) "-fno-short-enums" else "-fshort-enums")
        val wcharSize = lastOption(arguments, "--wchar32", "--wchar16")
        add(if (wcharSize == "--wchar32") "-fno-short-wchar" else "-fshort-wchar")
        when (lastOption(arguments, "--signed_chars", "--unsigned_chars")) {
            "--signed_chars" -> add("-fsigned-char")
            else -> add("-funsigned-char")
        }
        if (!cpp) return@buildList
        // clang has -fno-wchar for the C++ builtin type only. In C, wchar_t is
        // a library typedef, so --no_wchar there has no parser equivalent.
        if (lastOption(arguments, "--wchar", "--no_wchar") == "--no_wchar") add("-fno-wchar")
        val exceptions = lastOption(arguments, "--exceptions", "--no_exceptions") == "--exceptions"
        add(if (exceptions) "-fexceptions" else "-fno-exceptions")
        if (lastOption(arguments, "--rtti", "--no_rtti") == "--no_rtti") add("-fno-rtti")
        if (lastOption(arguments, "--using_std", "--no_using_std") == "--using_std") {
            ARMCC_USING_STD_HEADER?.let {
                add("-include")
                add(it.absolutePath)
            }
        }
    }

    /** armcc's --preinclude and SDCC's --include are not clang flags; clangd
     *  needs -include so the header's macros exist in the parser. RT-Thread's
     *  rtconfig_preinc.h is the canonical example: it carries the project
     *  defines an IDE must see. */
    private fun preincludeSwitches(arguments: List<String>): List<String> {
        val result = mutableListOf<String>()
        var index = 0
        while (index < arguments.size) {
            val argument = arguments[index]
            when {
                argument == "--preinclude" && index + 1 < arguments.size -> {
                    result += listOf("-include", arguments[index + 1])
                    index += 2
                }
                argument.startsWith("--preinclude=") -> {
                    result += listOf("-include", argument.removePrefix("--preinclude="))
                    index++
                }
                argument == "--include" && index + 1 < arguments.size -> {
                    result += listOf("-include", arguments[index + 1])
                    index += 2
                }
                argument.startsWith("--include=") -> {
                    result += listOf("-include", argument.removePrefix("--include="))
                    index++
                }
                else -> index++
            }
        }
        return result
    }

    /** The flags the knowledge probe runs with: the command's include
     *  directories plus their parents, and the flags that decide which macros
     *  the compiler exposes, including its -D/-U. The parser consumes
     *  CompilerInfo.defines, so a project define left only in the switches
     *  would never reach its macro table. Dropping these flags would measure
     *  the compiler's default configuration instead of the command's:
     *  armclang without
     *  "-mcpu=cortex-m7" reports "__ARM_ARCH 4" and no "__ARM_ARCH_7EM__", and
     *  without "-std=c99" it reports C17. The identity flags are also what a
     *  compiler refuses to run without — armcc fails preprocessing with
     *  "C9912E: No --cpu selected" and armclang with "no target architecture
     *  given". armclang falls back to the insight target when the command
     *  carries none. */
    private fun probeFlags(
        arguments: List<String>,
        dirs: List<File>,
        /** A remote probe runs in the build directory, so the command's own
         *  relative include flags are meaningful there; a local probe gets the
         *  absolutized [dirs] instead. */
        keepIncludeFlags: Boolean = false,
    ): List<String> {
        // SDCC selects its port and memory model only through these flags, and
        // they decide the predefined macro table and the pointer width, so the
        // probe has to replay them. A flag naming an unknown port is not
        // replayed: it would make the compiler refuse the probe.
        val sdcc = family == CompilerFamily.SDCC
        val preprocessor = mutableListOf<String>()
        var index = 0
        while (index < arguments.size) {
            val argument = arguments[index++]
            when {
                argument in probeValueFlags && index < arguments.size -> {
                    preprocessor += argument
                    preprocessor += arguments[index++]
                }
                sdcc && (argument in SDCC_PORT_FLAGS || argument.startsWith("--model-")) ->
                    preprocessor += argument
                argument == "-D" || argument == "-U" -> {
                    preprocessor += argument
                    if (index < arguments.size) preprocessor += arguments[index++]
                }
                argument.startsWith("-D") || argument.startsWith("-U") -> preprocessor += argument
                keepIncludeFlags &&
                        (argument == "-I" || argument == "-J" || argument == "-isystem" || argument == "-iquote") -> {
                    preprocessor += argument
                    if (index < arguments.size) preprocessor += arguments[index++]
                }
                keepIncludeFlags &&
                        (argument.startsWith("-I") || argument.startsWith("-J") ||
                                argument.startsWith("-isystem") || argument.startsWith("-iquote")) ->
                    preprocessor += argument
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

    /** The port a SDCC command selects, if it names one. The default port is
     *  mcs51, which is what the compiler reports when no flag is present. */
    private fun sdccPortOf(arguments: List<String>): String? =
        arguments.lastOrNull { it in SDCC_PORT_FLAGS }?.removePrefix("-m")

    /** The clang triple and parser flags that match armcc's --cpu/--fpu/--apcs.
     *  The driver flags are not clang flags, so without this mapping clangd
     *  infers the oldest ARM triple from __arm__ and parses every core as
     *  armv4t with the wrong FPU model. */
    private fun armCpuOf(arguments: List<String>): ArmCpu? {
        val spec = optionValue(arguments, "--cpu") ?: return null
        val base = spec.substringBefore('.').lowercase()
        val suffix = spec.substringAfter('.', "").lowercase()
        val triple = when (base) {
            "4" -> "armv4-none-eabi"
            "4t", "arm7tdmi", "arm7tdmi-s", "arm720t",
            "arm9tdmi", "arm920t", "arm922t",
            -> "armv4t-none-eabi"
            "5t" -> "armv5t-none-eabi"
            "5te", "arm9e-s", "arm946e-s", "arm966e-s" -> "armv5te-none-eabi"
            "5tej", "arm7ej-s", "arm926ej-s" -> "armv5tej-none-eabi"
            "6" -> "armv6-none-eabi"
            "6k" -> "armv6k-none-eabi"
            "6t2" -> "armv6t2-none-eabi"
            "6z" -> "armv6z-none-eabi"
            "6-m", "6s-m", "cortex-m0", "cortex-m0plus", "cortex-m1", "sc000",
            -> "thumbv6m-none-eabi"
            "7" -> "armv7-none-eabi"
            "7-a" -> "armv7a-none-eabi"
            "7-r", "cortex-r4", "cortex-r4f" -> "armv7r-none-eabi"
            "7-m", "cortex-m3", "cortex-m3-rev0", "sc300" -> "thumbv7m-none-eabi"
            "7e-m", "cortex-m4", "cortex-m7" -> "thumbv7em-none-eabi"
            "cortex-m23" -> "thumbv8m.base-none-eabi"
            "cortex-m33" -> "thumbv8m.main-none-eabi"
            else -> "arm-none-eabi"
        }
        val fpu = optionValue(arguments, "--fpu")
        val apcs = optionValue(arguments, "--apcs")
        return ArmCpu(triple, fpuParserFlags(base, suffix, fpu, apcs))
    }

    /** The last occurrence wins, because the compiler applies options from left
     *  to right and a profile-level option may be overridden by a target-level
     *  one. */
    private fun optionValue(arguments: List<String>, name: String): String? {
        var value: String? = null
        var index = 0
        while (index < arguments.size) {
            val argument = arguments[index]
            if (argument == name && index + 1 < arguments.size) {
                value = arguments[index + 1]
                index += 2
            } else {
                if (argument.startsWith("$name=")) value = argument.removePrefix("$name=")
                index++
            }
        }
        return value
    }

    /** The last of [names] on the command line; the compiler applies options from
     *  left to right, so a later flag overrides an earlier one. */
    private fun lastOption(arguments: List<String>, vararg names: String): String? =
        arguments.lastOrNull { it in names }

    /** The clang flags for the floating-point unit and calling convention.
     *  armcc spells the softfp variants "SoftVFP+<unit>" and the hardfp ones
     *  "<unit>"; the bare SoftVFP is software floating point. A --cpu suffix
     *  such as ".fp.sp" selects the unit when no --fpu is present. */
    private fun fpuParserFlags(
        core: String,
        cpuSuffix: String,
        fpu: String?,
        apcs: String?,
    ): List<String> {
        val hardFp = apcs?.contains("hardfp", ignoreCase = true) == true
        val softFp = apcs?.contains("softfp", ignoreCase = true) == true
        if (fpu != null) {
            val value = fpu.lowercase()
            val unit = fpuUnit(value)
            val abi = when {
                value.startsWith("softvfp") && unit == "softvfp" -> "soft"
                softFp -> "softfp"
                hardFp -> "hard"
                value.startsWith("softvfp") && unit != null -> "softfp"
                value.startsWith("softvfp") || value == "none" -> "soft"
                else -> "hard"
            }
            return listOfNotNull(unit?.let { "-mfpu=$it" }) + "-mfloat-abi=$abi"
        }
        val unit = when {
            cpuSuffix == "fp.dp" -> "fpv5-d16"
            cpuSuffix == "fp.sp" && core in setOf("cortex-m4") -> "fpv4-sp-d16"
            cpuSuffix == "fp.sp" -> "fpv5-sp-d16"
            core == "cortex-r4f" -> "vfpv3-d16"
            else -> null
        }
        val abi = when {
            softFp -> "softfp"
            unit != null -> "hard"
            hardFp -> "soft" // --apcs=hardfp without an FPU is a compiler error
            else -> "soft"
        }
        return listOfNotNull(unit?.let { "-mfpu=$it" }) + "-mfloat-abi=$abi"
    }

    private fun fpuUnit(value: String): String? = when {
        value.contains("fpv5_d16") || value.contains("fpv5-d16") -> "fpv5-d16"
        value.contains("fpv5-sp") || value.contains("fpv5_sp") -> "fpv5-sp-d16"
        value.contains("fpv4-sp") || value.contains("fpv4_sp") -> "fpv4-sp-d16"
        value.contains("vfpv4_d16") || value.contains("vfpv4-d16") -> "vfpv4-d16"
        value.contains("vfpv4") -> "vfpv4"
        value.contains("vfpv3_d16_fp16") || value.contains("vfpv3-d16-fp16") -> "vfpv3-d16-fp16"
        value.contains("vfpv3_d16") || value.contains("vfpv3-d16") -> "vfpv3-d16"
        value.contains("vfpv3_fp16") || value.contains("vfpv3-fp16") -> "vfpv3-fp16"
        value.contains("vfpv3") -> "vfpv3"
        value.contains("vfpv2") -> "vfpv2"
        value == "softvfp" -> "softvfp"
        value == "none" -> "none"
        else -> null
    }

    private data class ArmCpu(val triple: String, val parserFlags: List<String>)

    /** Flags that change the predefined macro table and can be replayed on a
     *  preprocessing run: the target, architecture, language standard,
     *  preincludes, and GNU version. Output, dependency and warning flags are
     *  deliberately left out: "-o" would redirect the probe output away from
     *  the captured stdout. */
    private val probeValueFlags = setOf(
        "--cpu", "--target", "--fpu", "--apcs",
        "--preinclude", "--include", "--gnu_version",
        "-std", "--std", "-mcpu", "-march", "-mfpu", "-mfloat-abi",
    )

    private val probeStandaloneFlags = setOf(
        "-mthumb", "-marm", "-mbig-endian", "-mlittle-endian",
        "-c99", "--c99", "-c90", "--c90", "-cpp", "--cpp", "--cpp11", "-cpp11",
        "--gnu", "--signed_chars", "--unsigned_chars", "--enum_is_int",
        "--wchar16", "--wchar32", "--using_std", "--no_using_std", "--no_wchar",
        "--exceptions", "--no_exceptions", "--rtti", "--no_rtti",
    )

    private val probeFlagPrefixes = listOf(
        "-std=", "--std=", "--std-",
        "-mcpu=", "-march=", "-mfpu=", "-mfloat-abi=",
        "--target=", "--cpu=", "--fpu=", "--apcs=", "--gnu_version=",
        "--preinclude=", "--include=",
    )

    /** The ports SDCC 4.6 accepts; each flag selects both the backend and the
     *  predefined macro table. */
    private val SDCC_PORT_FLAGS = setOf(
        "-mmcs51", "-mz80", "-mz180", "-mr2k", "-mr2ka", "-mr3ka", "-mr4k", "-mr5k",
        "-mr6k", "-msm83", "-mtlcs90", "-mez80", "-mz80n", "-mr800", "-mds390",
        "-mpic16", "-mpic14", "-mtinint", "-mds400", "-mhc08", "-ms08", "-mstm8",
        "-mpdk13", "-mpdk14", "-mpdk15", "-mmos6502", "-mmos65c02", "-mf8",
    )

    /** Parser-only switches the real compilers reject; the compile-file action
     *  drops them through [XMakeManagedCompiler.createOptionsFilter]. */
    private val PARSER_ONLY_SWITCHES = setOf(
        "-fshort-enums", "-fno-short-enums", "-fshort-wchar", "-fno-short-wchar",
        "-fsigned-char", "-funsigned-char", "-fno-wchar",
        "-fexceptions", "-fno-exceptions", "-fno-rtti", "-ffreestanding",
        // Parser dialect flags added by the native workspace for the ARM compilers.
        "-fasm-blocks", "-fdeclspec",
    )
    private val PARSER_ONLY_VALUE_SWITCHES = setOf("--target", "-mfpu", "-mfloat-abi", "-include")
    private val PARSER_ONLY_PREFIXES = listOf("--target=", "-mfpu=", "-mfloat-abi=")

    /** Clang's target macros that armcc does not define. The measured armcc
     *  table uses the __TARGET_* names; a parser that keeps clang's copies
     *  makes GCC-style checks true on a compiler where they are false.
     *  __thumb__/__thumb stay: armcc really defines them. */
    private val ARMCC_FORGED_MACROS = listOf(
        "__ARMEL__", "__ARM_32BIT_STATE", "__ARM_ACLE",
        "__ARM_ARCH", "__ARM_ARCH_PROFILE",
        "__ARM_ARCH_ISA_ARM", "__ARM_ARCH_ISA_THUMB",
        "__ARM_ARCH_4__", "__ARM_ARCH_4T__",
        "__ARM_ARCH_5T__", "__ARM_ARCH_5TE__", "__ARM_ARCH_5TEJ__",
        "__ARM_ARCH_6__", "__ARM_ARCH_6J__", "__ARM_ARCH_6K__",
        "__ARM_ARCH_6Z__", "__ARM_ARCH_6T2__",
        "__ARM_ARCH_7__", "__ARM_ARCH_7A__", "__ARM_ARCH_7R__",
        "__ARM_ARCH_6M__", "__ARM_ARCH_7M__", "__ARM_ARCH_7EM__",
        "__ARM_ARCH_8M_BASE__", "__ARM_ARCH_8M_MAIN__", "__ARM_ARCH_EXT_IDIV__",
        "__ARM_FEATURE_CLZ", "__ARM_FEATURE_COPROC", "__ARM_FEATURE_DSP",
        "__ARM_FEATURE_FMA", "__ARM_FEATURE_IDIV", "__ARM_FEATURE_LDREX",
        "__ARM_FEATURE_QBIT", "__ARM_FEATURE_SAT", "__ARM_FEATURE_SIMD32",
        "__ARM_FEATURE_UNALIGNED", "__ARM_FEATURE_CMSE",
        "__ARM_FEATURE_DIRECTED_ROUNDING", "__ARM_FEATURE_NUMERIC_MAXMIN",
        "__ARM_EABI__", "__ARM_FPV5__",
        "__ARM_SIZEOF_MINIMAL_ENUM", "__ARM_SIZEOF_WCHAR_T",
        "__ARM_FP", "__ARM_FP16_ARGS", "__ARM_FP16_FORMAT_IEEE",
        "__ARM_PCS", "__ARM_PCS_VFP",
        "__ARM_VFPV2__", "__ARM_VFPV3__", "__ARM_VFPV4__", "__VFP_FP__",
        "__thumb2__",
    )

    /** The clang driver's own identity macros. They are removed for compilers
     *  that do not define them, and re-added from the measured table when the
     *  compiler's GNU mode really does define them (armcc --gnu). */
    private val COMPILER_IDENTITY_UNDEFINES = listOf(
        "-U__GNUC__", "-U__GNUC_MINOR__", "-U__GNUC_PATCHLEVEL__",
        "-U__GNUC_STDC_INLINE__", "-U__GNUC_GNU_INLINE__",
        "-U__clang__", "-U__clang_major__", "-U__clang_minor__",
        "-U__clang_patchlevel__", "-U__clang_version__",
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

    private fun rawIncludeDirs(arguments: List<String>): List<String> {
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
        return raw
    }

    private fun includeDirs(arguments: List<String>, workingDir: File?): List<File> =
        rawIncludeDirs(arguments).asSequence()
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

    /** Includes of a command that runs on a build host: absolute in that host's
     *  spelling. The local file system cannot stat them, so the local-directory
     *  filter does not apply; CLion's host layer maps them to its remote view. */
    private fun hostIncludeDirs(arguments: List<String>, workingDirectory: String?): List<File> =
        rawIncludeDirs(arguments).asSequence()
            .mapNotNull { path ->
                val absolute = when {
                    path.startsWith("/") || WINDOWS_ABSOLUTE_PATH.matches(path) -> path
                    workingDirectory != null -> workingDirectory.trimEnd('/', '\\') + "/" + path
                    else -> return@mapNotNull null
                }
                File(absolute)
            }
            .distinct()
            .toList()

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
 *  accepts __declspec with a deprecation warning, so no shims are declared. */
private fun CompilerFamily.dialectDefines(sdccPort: String? = null): List<String> = when (this) {
    CompilerFamily.ARMCC -> listOf(
        "#define __declspec(x)",
        "#define __weak",
        "#define __forceinline",
        // AC5's own keywords, verified against armcc 5.06: any of them left in the
        // source is an "unknown type name" or a broken declarator for the parser.
        // They only carry calling-convention/layout semantics, which code insight
        // does not need, so erasing them keeps the declarations readable.
        "#define __irq",
        "#define __swi(x)",
        "#define __svc(x)",
        "#define __svc_indirect(x)",
        "#define __svc_indirect_r7(x)",
        "#define __value_in_regs",
        "#define __pure",
        "#define __packed",
        "#define __align(x)",
        "#define __global_reg(x)",
        "#define __softfp",
        "#define __int64 long long",
        // Intrinsics used as statements; the erasure has to keep the semicolon valid.
        "#define __schedule_barrier() ((void)0)",
        "#define __breakpoint(x) ((void)0)",
    )
    // Arm Compiler 6 still accepts __declspec (deprecated, warns); the IDE's own
    // parser does not enable the dialect from the command line, so erasing it keeps
    // the declaration readable in both engines.
    CompilerFamily.ARMCLANG -> listOf("#define __declspec(x)")
    CompilerFamily.SDCC -> buildList {
        // Storage qualifiers and SFR declarations from the sdcc manual.
        add("#define __data")
        add("#define __code")
        add("#define __idata")
        add("#define __pdata")
        add("#define __xdata")
        add("#define __near")
        add("#define __far")
        add("#define __intrinsic")
        add("#define __no_init")
        // The multi-byte SFR types appear in SDCC's own device headers.
        add("#define __sfr volatile unsigned char")
        add("#define __sbit volatile unsigned char")
        add("#define __sfr16 volatile unsigned int")
        add("#define __sfr32 volatile unsigned long")
        add("#define __bit unsigned char")
        // __at(0x80) is used after the type in SFR declarations and after the
        // name in variables; erasing it parses both, and the placement itself
        // is not needed for code insight.
        add("#define __at(x)")
        // __interrupt carries a vector on mcs51 and stands alone on the other
        // ports; one macro cannot expand both spellings.
        if (sdccPort == "mcs51") {
            add("#define __interrupt(x)")
            add("#define __using(x)")
        } else {
            add("#define __interrupt")
        }
        add("#define __reentrant")
        add("#define __critical")
        add("#define __naked")
    }
}

/** The directory the compile-commands entries run the compiler from, which a
 *  relative include path resolves against. Falls back to the project root for
 *  a manually linked compilation database without a usable entry. A WSL
 *  build writes this in drvfs spelling; the translation lets every local
 *  File operation work. */
private fun includeBaseDirectory(project: Project): File? =
    compileCommandsContext(project)?.workingDirectory?.let { File(drvfsToWindows(it)) }
        ?: nativeProjectDirectoryPath(project)?.let(::File)
        ?: project.basePath?.let(::File)

/** The host that runs the compiler: the compilation database names one when it
 *  exists, and the native workspace's toolkit names it otherwise. Without either,
 *  the probe stays on this machine. */
private fun compilerHost(project: Project): ToolkitHost? =
    compileCommandsContext(project)?.host ?: project.projectModelToolkit()?.host

/** The compile directory in the build host's spelling. The database carries one;
 *  a native-only project falls back to the directory its model was generated for
 *  (drvfs for WSL, the remote path for SSH). */
private fun compilerWorkingDirectory(project: Project): String? =
    compileCommandsContext(project)?.workingDirectory ?: nativeProjectDirectoryPath(project)

private fun nativeProjectDirectoryPath(project: Project): String? = runCatching {
    val toolkit = project.projectModelToolkit() ?: return@runCatching null
    project.xmakeProjectDirectories.resolveProjectDirectory(toolkit)
}.getOrNull()

/** The compiler in the build host's spelling. CLion hands a File whose POSIX path has
 *  lost its separators on Windows (\usr\bin\sdcc); a real Windows executable
 *  reached through drvfs keeps its drive letter and stays local. */
private fun hostExecutablePath(executable: File, host: ToolkitHost?): String? {
    if (host == null || host.type == ToolkitHostType.LOCAL) return null
    val path = executable.path
    if (WINDOWS_ABSOLUTE_PATH.matches(path)) return null
    return path.replace('\\', '/')
}

/** A Windows path is reachable from this machine; a host path is not. */
private val WINDOWS_ABSOLUTE_PATH = Regex("[A-Za-z]:[\\/].*")
