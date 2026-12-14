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
 *
 * @file        XMakeModelCompilers.kt
 *
 */

package io.xmake.clion.native

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.jetbrains.cidr.cpp.toolchains.CPPEnvironment
import com.jetbrains.cidr.cpp.toolchains.CPPToolSet
import com.jetbrains.cidr.cpp.toolchains.CPPToolchains
import com.jetbrains.cidr.lang.CLanguageKind
import com.jetbrains.cidr.lang.OCLanguageKind
import com.jetbrains.cidr.lang.toolchains.CidrToolEnvironment
import com.jetbrains.cidr.lang.workspace.compiler.OCCompilerKind
import com.jetbrains.cidr.lang.workspace.compiler.resolver.OCCompilerResolver
import io.xmake.clion.compdb.XMakeCompilerResolver
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.project.toolkit.sshConfigOrNull
import io.xmake.project.toolkit.wslDistributionOrNull
import io.xmake.run.command.XMakeModel
import io.xmake.run.command.XMakeModelToolchain
import io.xmake.run.command.XMakeModelTarget
import io.xmake.run.command.projectModelToolkit
import java.io.File
import java.nio.file.Path

private val Log = logger<XMakeWorkspace>()

/** The compiler kind of [executable] through the platform resolver chain, so this
 *  plugin's claimed kinds behave exactly like in the compilation database flow.
 *  The environment comes from the model itself, so no CLion toolchain is needed for
 *  the resolve model to be correct. */
internal fun compilerKindOf(
    project: Project,
    executable: String?,
    environment: CidrToolEnvironment?,
): OCCompilerKind? {
    if (executable == null) return null
    val hostType = project.projectModelToolkit()?.host?.type
    if (hostType == null || hostType == ToolkitHostType.LOCAL) {
        if (environment != null) {
            runCatching { OCCompilerResolver.resolve(project, Path.of(executable), environment) }
                .onFailure { Log.warn("Could not resolve the compiler kind of $executable", it) }
                .getOrNull()
                ?.let { return it }
        }
    }
    // A remote compiler is not reachable from here: the platform chain needs a
    // local file, but this plugin's claimed kinds are recognized by name — and
    // their probe runs on the build host, so the claim still applies.
    if (environment != null) {
        XMakeCompilerResolver().resolveOrNull(project, Path.of(executable), environment)
            ?.let { return it }
    }
    return builtInKindByName(executable.substringAfterLast('/').substringAfterLast('\\'))
}

/** The platform's built-in compiler kind for a well-known executable name. */
private fun builtInKindByName(executableName: String): OCCompilerKind? =
    when (executableName.lowercase().removeSuffix(".exe")) {
        "gcc", "g++", "cc", "c++" -> com.jetbrains.cidr.lang.workspace.compiler.GCCCompilerKind
        "clang", "clang++" -> com.jetbrains.cidr.lang.workspace.compiler.ClangCompilerKind
        "clang-cl" -> com.jetbrains.cidr.lang.workspace.compiler.ClangClCompilerKind
        "cl" -> com.jetbrains.cidr.lang.workspace.compiler.MSVCCompilerKind
        else -> null
    }

/** The settings switches of one command: the compile command minus its output and
 *  dependency-file flags. CLion's compiler probe reuses these switches for a
 *  preprocessing run (it adds -E / /E itself), so a `-c` together with a
 *  `-Fo build/....obj` makes the probe try to write an object file and fail before
 *  any header is found. The compile-file action rebuilds the output flags.
 */
internal fun probeSafeSwitches(arguments: List<String>, sourcePath: String?): List<String> {
    val dropValueFlags = setOf("-o", "-MF", "-MT", "-MQ", "-MJ", "/Fo", "/Fd", "/Fp", "/Fe")
    val dropFlags = setOf(
        "-c", "/c", "-S", "/S", "-E", "/E", "/EP", "/P",
        "-MD", "-MMD", "/MD", "/MDd", "/MT", "/MTd",
    )
    val dropPrefixes = listOf(
        "-o", "-Fo", "-Fd", "-Fp", "-Fe", "/Fo", "/Fd", "/Fp", "/Fe", "-MF", "--output=",
    )
    val result = mutableListOf<String>()
    var index = 0
    while (index < arguments.size) {
        val argument = arguments[index]
        when {
            argument in dropValueFlags -> index += if (index + 1 < arguments.size) 2 else 1
            argument in dropFlags -> index++
            dropPrefixes.any { argument.startsWith(it) } -> index++
            sourcePath != null && argument == sourcePath -> index++
            else -> {
                result += argument
                index++
            }
        }
    }
    return result
}

internal fun XMakeModelTarget.toolchainExecutable(model: XMakeModel, language: String): String? {
    val toolKey = when (language) {
        "c" -> "cc"
        "c++" -> "cxx"
        else -> return null
    }
    val byName = model.configuration.toolchains.associateBy { it.name }
    // Prefer the target's declared toolchains; a declared entry may be an empty
    // shell (2.8.7 carries an "envs" pseudo toolchain with no tools), so fall
    // back to the first toolchain that actually provides the tool.
    for (name in toolchains) {
        byName[name]?.tools?.get(toolKey)?.let { return it }
    }
    for (toolchain in model.configuration.toolchains) {
        toolchain.tools[toolKey]?.let { return it }
    }
    return null
}

/** A [CPPEnvironment] that also carries the model's run environments. The platform
 *  host (and therefore the probes) comes from the environment; the toolset map alone
 *  can lack the compiler's own bin directory on PATH, which leaves e.g. an MSYS gcc
 *  unable to start (its runtime DLLs live there). */
private class ModelEnvironment(
    toolchain: CPPToolchains.Toolchain,
    project: Project,
    contentRoot: File?,
    private val runenvs: Map<String, String>,
) : CPPEnvironment(toolchain, project, contentRoot) {
    override fun prepare(
        commandLine: com.intellij.execution.configurations.GeneralCommandLine,
        prepareFor: PrepareFor,
    ) {
        super.prepare(commandLine, prepareFor)
        for ((name, value) in runenvs) {
            commandLine.withEnvironment(name, value)
        }
    }
}

/** The Visual Studio installation root of a cl.exe path: everything before its
 *  "\VC\\" component. */
private fun msvcRootOf(compilerPath: String): String? {
    val parts = compilerPath.replace('/', '\\').split('\\')
    val index = parts.indexOfFirst { it.equals("VC", ignoreCase = true) }
    return if (index > 1) parts.take(index).joinToString("\\") else null
}

/** The installation root of an already registered MSVC toolchain, if any. */
private fun registeredMsvcRoot(): String? =
    runCatching {
        CPPToolchains.getInstance().toolchains
            .firstOrNull { it.toolSetKind == CPPToolSet.Kind.MSVC }
            ?.toolSetPath
            ?.takeIf { it.isNotBlank() }
    }.getOrNull()

/** The environment of the model: a real CPPEnvironment for the toolkit host. The
 *  compiler probes run through it (it owns the platform HostMachine), which is why a
 *  hand-built CidrToolEnvironment produced no system headers at all. The toolchain is
 *  constructed here and never registered in the CLion toolchain list.
 *  [primary] is the model toolchain of the target being committed; its tools choose
 *  the toolset and its run environments are carried into every probe command. */
internal fun modelEnvironment(
    project: Project,
    contentRoot: File?,
    model: XMakeModel,
    primary: XMakeModelToolchain?,
): CPPEnvironment? {
    val toolkit = project.projectModelToolkit() ?: return null
    return runCatching {
        val toolchain = CPPToolchains.Toolchain(com.intellij.util.system.OS.CURRENT)
        when (toolkit.host.type) {
            ToolkitHostType.WSL -> {
                toolchain.setToolSetKind(CPPToolSet.Kind.WSL)
                toolchain.toolSetPath = toolkit.host.wslDistributionOrNull()?.msId ?: return null
            }
            ToolkitHostType.SSH -> {
                val config = toolkit.host.sshConfigOrNull() ?: return null
                toolchain.hostData = com.jetbrains.cidr.system.HostData(config.id, config)
            }
            else -> {
                // A local build: the toolset must match the compiler family, because
                // the environment it prepares is what the probes run with. A GCC on
                // Windows under the default MSVC toolset pollutes INCLUDE/LIB and the
                // probe returns nothing.
                val compiler = primary?.tools?.get("cxx")
                    ?: primary?.tools?.get("cc")
                    ?: model.configuration.toolchains
                        .firstNotNullOfOrNull { it.tools["cxx"] ?: it.tools["cc"] }
                val compilerPath = (compiler ?: "").lowercase()
                if (compilerPath.contains("cl.exe") || compilerPath.endsWith("/cl")) {
                    toolchain.setToolSetKind(CPPToolSet.Kind.MSVC)
                    // The MSVC toolset locates vcvarsall.bat from its installation root;
                    // without it every probe fails with "Cannot locate vcvarsall.bat".
                    val raw = compiler
                        ?: model.configuration.toolchains
                            .firstNotNullOfOrNull { it.tools["cxx"] ?: it.tools["cc"] }
                        .orEmpty()
                    toolchain.toolSetPath = msvcRootOf(raw)
                        ?: registeredMsvcRoot()
                        ?: toolchain.toolSetPath
                } else {
                    toolchain.setToolSetKind(CPPToolSet.Kind.SYSTEM_WINDOWS_TOOLSET)
                }
            }
        }
        toolchain.name = "XMake model"
        val runenvs = primary?.runenvs?.takeIf { envs -> envs.isNotEmpty() }
            ?: model.configuration.toolchains
                .firstNotNullOfOrNull { it.runenvs.takeIf { envs -> envs.isNotEmpty() } }
            ?: emptyMap()
        ModelEnvironment(toolchain, project, contentRoot, runenvs)
    }.onFailure { Log.warn("Could not build the model environment", it) }.getOrNull()
}

internal fun languageKindOf(language: String): OCLanguageKind? = when (language) {
    "c" -> CLanguageKind.C
    "c++" -> CLanguageKind.CPP
    else -> null
}
