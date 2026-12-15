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
package io.xmake.run.command

import com.intellij.execution.configuration.EnvironmentVariablesData
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.openapi.project.Project
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.project.toolkit.ToolkitHostType.LOCAL
import io.xmake.project.toolkit.ToolkitHostType.SSH
import io.xmake.project.toolkit.ToolkitHostType.WSL
import io.xmake.project.xmakeSettings
import io.xmake.utils.SystemUtils
import io.xmake.utils.cli.DEFAULT_TARGET
import io.xmake.utils.cli.QUERY_ENVIRONMENT
import io.xmake.utils.cli.XMakeCommandLine
import io.xmake.utils.cli.xmake
import io.xmake.utils.execute.createProcess
import java.io.File
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.security.MessageDigest
import java.util.Base64
import java.util.HexFormat

/** Builds commands from one project-owned build profile captured at construction time. */
internal class XMakeCommandFactory(
    private val project: Project,
    private val profile: XMakeBuildProfile,
    toolkit: Toolkit? = null,
) {
    private val compileCommandsPath = project.xmakeSettings.compileCommandsPath
    val compileCommandsGeneratedPath: String = compileCommandsGeneratedPath(compileCommandsPath)
    private val compileCommandsOutputDirectory: String? = compileCommandsOutputDirectory(compileCommandsGeneratedPath)
    /** The toolkit every command from this factory runs on: the preview-selected installation,
     *  or the profile toolkit. Construction throws RuntimeConfigurationError when it is absent
     *  or unavailable. */
    val toolkit: Toolkit = toolkit ?: profile.resolveToolkit(project)
        ?.takeIf { it.isAvailable }
        ?: throw RuntimeConfigurationError(
            "XMake toolkit is not set, is unavailable in this project, or is no longer registered",
        )

    private val buildDirectoryOption = profile.buildDirectory.takeIf { it.isNotEmpty() }

    private val configureArguments: List<String> = xmake(this.toolkit).apply {
        args("-m", profile.buildMode)
        option("-p" to profile.platform.takeUnless { it == XMakeBuildProfile.USE_XMAKE_DEFAULT })
        option("-a" to profile.architecture.takeUnless { it == XMakeBuildProfile.USE_XMAKE_DEFAULT })
        if (profile.toolchain != XMakeBuildProfile.USE_XMAKE_DEFAULT) {
            args("--toolchain=${profile.toolchain}")
        }
        if (profile.platform == ANDROID_PLATFORM && profile.androidNdkDirectory.isNotEmpty()) {
            args("--ndk=${profile.androidNdkDirectory}")
        }
        option("-o" to buildDirectoryOption)
        if (profile.configureArguments.isNotEmpty()) {
            parsedArgs(profile.configureArguments)
        }
    }.arguments

    private val projectDirectory: String = project.xmakeProjectDirectories.resolveProjectDirectory(this.toolkit)
    private val configurationDirectory: String = profileConfigurationDirectory(
        profile.id,
        this.toolkit,
        projectDirectory,
        configureArguments,
    )

    internal fun remotePathMapper(): RemotePathMapper =
        RemotePathMapper.forToolkit(toolkit, projectDirectory, project)

    fun createBuild(): XMakeCommand = createTargetBuild(DEFAULT_TARGET)

    fun createTargetBuild(targetName: String): XMakeCommand = createCommand {
        build {
            target = targetName
            verbose = profile.verbose
        }
    }

    fun createRebuild(): XMakeCommand = createCommand {
        build {
            rebuild = true
            verbose = profile.verbose
        }
    }

    fun createClean(): XMakeCommand = createCommand {
        // `clean -a` also removes the cached configuration for the profile, which a
        // subsequent configure rebuilds.
        clean {
            all = true
            verbose = profile.verbose
        }
    }

    fun createCleanConfiguration(): XMakeCommand = createCommand {
        config {
            clean = true
            yes = true
            verbose = profile.verbose
            outputDirectory = buildDirectoryOption
        }
    }

    fun createConfigure(): XMakeCommand {
        val command = createCommand {
            config {
                yes = true
                arguments = configureArguments
                verbose = profile.verbose
            }
        }
        return XMakeCommand(
            command.commandLine, command.toolkit, command.workingDirectory,
            command.configurationDirectory, isConfigure = true,
        )
    }

    fun createUpdateCMakeLists(): XMakeCommand = createCommand {
        project {
            kind = "cmake"
            yes = true
        }
    }

    /** The database is generated in the plain mode: the clangd mode decorates `cl.exe`
     *  entries with clang-only `-imsvc` include flags, which the named compiler cannot
     *  parse. */
    fun createUpdateCompileCommands(): XMakeCommand = createCommand {
        project {
            kind = "compile_commands"
            outputDirectory = compileCommandsOutputDirectory
        }
    }

    /** Generates the native project model JSON: `xmake lua model.lua <output>`. The
     *  script ships with the plugin and dumps the current configuration's targets,
     *  toolchains (with run environments) and per-file compile commands. */
    fun createUpdateModel(): XMakeCommand {
        val scriptPath = stageModelScript()
        return createCommand(environmentOverrides = QUERY_ENVIRONMENT) {
            lua {
                script = scriptPath
                scriptArguments = listOf(modelOutputPath)
            }
        }
    }

    /** Copies the bundled exporter into the project's IDE directory and returns its
     *  path in the toolkit host's spelling. */
    private fun stageModelScript(): String =
        stageScript(MODEL_SCRIPT_NAME, "The project model script was not found")

    /** Copies one bundled xmake script into the project's IDE directory. A script
     *  staged in the local Temp is unreachable from a WSL distribution or an SSH host,
     *  so every script the build host runs goes through the project directory. */
    private fun stageScript(scriptName: String, missingMessage: String): String {
        val source = SystemUtils.getScriptPath(scriptName)
            ?: throw RuntimeConfigurationError(missingMessage)
        val content = File(source).readText()
        val scriptDirectory = hostPath(toolkit.host.type, projectDirectory, MODEL_SCRIPT_DIRECTORY)
        val scriptPath = "$scriptDirectory/$scriptName"
        when (toolkit.host.type) {
            LOCAL -> File(scriptPath).apply { parentFile?.mkdirs() }.writeText(content)
            // The project lies under the distribution's mount or inside the distribution:
            // where its directory is on this machine is the distribution's answer, not a guess.
            WSL -> File(toolkit.host.requireWslDistribution().getWindowsPath(scriptPath))
                .apply { parentFile?.mkdirs() }
                .writeText(content)
            SSH -> writeRemoteFile(scriptPath, content)
        }
        return scriptPath
    }

    /** Writes a file on an SSH host through the host channel. The path and the payload travel
     *  as arguments to the shell, not inside its command string: a quote, a `$` or a blank in
     *  the project directory is then the argument it is, and base64 keeps the content intact. */
    private fun writeRemoteFile(remotePath: String, content: String) {
        val encoded = Base64.getEncoder().encodeToString(content.toByteArray(UTF_8))
        val commandLine = GeneralCommandLine("sh")
            .withParameters(
                "-c",
                "mkdir -p \"\$(dirname \"\$1\")\" && printf %s \"\$2\" | base64 -d > \"\$1\"",
                "sh",
                remotePath,
                encoded,
            )
        val process = commandLine.createProcess(toolkit)
        val exit = if (process.waitFor(REMOTE_WRITE_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)) {
            process.exitValue()
        } else {
            process.destroyForcibly()
            throw RuntimeConfigurationError(
                "Staging $remotePath on the SSH host did not finish within $REMOTE_WRITE_TIMEOUT_SECONDS s",
            )
        }
        if (exit != 0) {
            throw RuntimeConfigurationError("Could not stage $remotePath on the SSH host (exit $exit)")
        }
    }

    /** The model file this profile generates: one file per profile, at the IDE-owned
     *  .idea/xmake/profiles/<profileId>/ level (not inside the per-configuration hash
     *  directory — the model always describes the latest reload of this profile, and
     *  every reload overwrites it). */
    val modelOutputPath: String =
        configurationDirectory.replace('\\', '/').substringBeforeLast('/') +
            "/" + XMAKE_MODEL_FILE_NAME

    fun createRun(
        targetName: String,
        arguments: String,
        launchWorkingDirectory: String,
        environment: EnvironmentVariablesData,
    ): XMakeCommand {
        val resolvedLaunchWorkingDirectory = resolveLaunchWorkingDirectory(
            project,
            toolkit,
            launchWorkingDirectory,
        )
        return createCommand(
            environmentVariables = environment,
        ) {
            run {
                workingDirectory = resolvedLaunchWorkingDirectory
                target = targetName
                parsedArguments = arguments
            }
        }
    }

    fun createTargetPathQuery(targetName: String): XMakeCommand {
        val scriptPath = stageScript(TARGET_PATH_SCRIPT_NAME, "The target path script was not found")
        return createCommand(environmentOverrides = QUERY_ENVIRONMENT) {
            lua {
                script = scriptPath
                target = targetName
            }
        }
    }

    fun createInfoQuery(queryName: String, jsonOutput: Boolean = true): XMakeCommand =
        createCommand(environmentOverrides = QUERY_ENVIRONMENT) {
            show(queryName, json = jsonOutput)
        }

    /** One `xmake lua <path>` execution of the bundled API dump: the inline form mis-parses
     *  longer scripts (module-name resolution), so the script is staged like every other. */
    fun createApiDump(): XMakeCommand =
        createCommand(environmentOverrides = QUERY_ENVIRONMENT) {
            lua {
                inline = false
                script = stageScript(DUMP_SCRIPT_NAME, "The API dump script was not found")
            }
        }

    private fun createCommand(
        environmentVariables: EnvironmentVariablesData = EnvironmentVariablesData.DEFAULT,
        environmentOverrides: Map<String, String> = emptyMap(),
        configure: XMakeCommandLine.() -> Unit,
    ): XMakeCommand {
        val line = xmake(toolkit)
            .apply(configure)
            .withWorkDirectory(projectDirectory)
            .withRedirectErrorStream(false)
        environmentVariables.configureCommandLine(line, true)
        // Must stay after configureCommandLine, which writes the user environment block.
        line.environment.putAll(mapOf(XMAKE_CONFIG_DIRECTORY_ENV to configurationDirectory) + environmentOverrides)
        return XMakeCommand(line, toolkit, projectDirectory, configurationDirectory)
    }

    private companion object {
        private const val ANDROID_PLATFORM = "android"

        /** The bundled project model exporter script. */
        private const val MODEL_SCRIPT_NAME = "model.lua"
        private const val TARGET_PATH_SCRIPT_NAME = "targetpath.lua"
        private const val DUMP_SCRIPT_NAME = "xmake-api-dump-v2.lua"
        private const val MODEL_SCRIPT_DIRECTORY = ".idea/xmake"

        private const val REMOTE_WRITE_TIMEOUT_SECONDS: Long = 10

        private fun compileCommandsOutputDirectory(generatedPath: String): String? =
            generatedPath.substringBeforeLast('/', "").takeIf { it.isNotEmpty() }

        private fun profileConfigurationDirectory(
            profileId: String,
            toolkit: Toolkit,
            workingDirectory: String,
            configureArguments: List<String>,
        ): String {
            require(XMakeBuildProfile.isValidId(profileId)) {
                "Invalid XMake build profile ID: $profileId"
            }
            return hostPath(
                toolkit.host.type,
                workingDirectory,
                ".idea/xmake/profiles/$profileId/${configurationHash(toolkit, workingDirectory, configureArguments)}",
            )
        }

        private fun hostPath(hostType: ToolkitHostType, basePath: String, relativePath: String): String =
            when (hostType) {
                LOCAL -> Path.of(basePath).resolve(relativePath).toString()
                WSL, SSH -> "${basePath.trimEnd('/')}/$relativePath"
            }

        private fun configurationHash(
            toolkit: Toolkit,
            workingDirectory: String,
            configureArguments: List<String>,
        ): String {
            val identity = buildString {
                appendField("xmake-configuration-v1")
                appendField(toolkit.host.id.canonical)
                appendField(toolkit.path)
                appendField(toolkit.version)
                appendField(workingDirectory)
                configureArguments.forEach { argument -> appendField(argument) }
            }
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(UTF_8)),
            )
        }

        private fun StringBuilder.appendField(value: String) {
            append(value.length).append(':').append(value)
        }
    }
}

/** The project-scoped entry for building xmake commands outside the command context of
 *  one build profile ([withProfileCommands]). */
internal fun Project.xmakeCommands(profile: XMakeBuildProfile): XMakeCommandFactory =
    XMakeCommandFactory(this, profile)

/** Generated file path relative to the project directory; xmake always names the file
 *  compile_commands.json, so only the directory part of [setting] applies. */
internal fun compileCommandsGeneratedPath(setting: String): String {
    val normalized = setting.trim().replace('\\', '/').trimEnd('/')
    if (normalized.isEmpty()) return COMPILE_COMMANDS_FILE_NAME
    val directory = normalized.substringBeforeLast('/', "")
    return if (directory.isEmpty()) COMPILE_COMMANDS_FILE_NAME else "$directory/$COMPILE_COMMANDS_FILE_NAME"
}
