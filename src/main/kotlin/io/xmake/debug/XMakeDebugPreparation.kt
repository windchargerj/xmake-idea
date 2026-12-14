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
package io.xmake.debug

import com.intellij.execution.ExecutionException
import com.intellij.notification.NotificationType
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil
import io.xmake.utils.notify
import io.xmake.build.XMakeBuildTask
import io.xmake.build.XMakeBuildTaskExecution
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.run.command.RemotePathMapper
import io.xmake.run.command.XMakeExecutor
import io.xmake.run.command.XMakeModelRunenvs
import io.xmake.run.command.linkedProjectModel
import io.xmake.run.state.XMakeDebugState
import io.xmake.utils.cli.DEFAULT_TARGET
import java.io.File
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

private val Log = Logger.getInstance("io.xmake.debug.XMakeDebugPreparation")

/**
 * Builds the debug target through [com.intellij.task.ProjectTaskManager] (same path as the Build
 * action, so it shows in CLion's Build tool window). Must run *before* [prepareXMakeDebugLaunch]
 * acquires the XMake execution mutex — see [io.xmake.run.command.XMakeExecutor.submitAfter].
 */
internal suspend fun prepareXMakeDebugBuild(project: Project, state: XMakeDebugState) {
    warnAboutBuildMode(project, state.buildMode)
    XMakeBuildTaskExecution.run(
        project,
        XMakeBuildTask(
            presentableName = "Build '${state.targetName}'",
            commands = listOf(state.configureCommand, state.buildCommand),
        ),
    )
}

internal suspend fun prepareXMakeDebugLaunch(
    state: XMakeDebugState,
    project: Project,
    execution: XMakeExecutor,
): XMakeDebugLaunch {
    // The workspace model already names the built executable and its run directory.
    // Asking xmake again is only the fallback for targets the model does not carry or
    // for a model whose output is no longer on disk.
    val debugTarget = resolveModelDebugTarget(state, project)
        ?: resolveDebugTarget(
            state,
            execution.captureStandardOutput(state.targetPathCommand),
            project,
        )
    // The native path takes its debugger from the active debug profile; DAP settings only apply in DAP mode.
    val driver = if (state.useDapDriver) resolveDapDriver(project, state) else XMakeDebugDriver.Native
    return XMakeDebugLaunch(
        executablePath = debugTarget.executableFile.absolutePath,
        driver = driver,
        targetName = state.targetName,
        arguments = state.arguments.ifEmpty { debugTarget.runargs },
        // The raw add/set environments ride with the launch: the debugger applies them
        // per host, where `xmake run` would apply them.
        runenvs = debugTarget.runenvs,
        environment = state.environment,
        workingDirectory = state.launchWorkingDirectory ?: debugTarget.runDirectoryPath,
        remoteExecutablePath = debugTarget.remoteExecutablePath,
    )
}

private data class DebugTarget(
    /** The executable this machine can read: the build output here or inside the WSL
     *  distribution; for SSH, the local path in the synced tree (the debugger runs on
     *  the remote host and reads the target there). */
    val executableFile: File,
    /** The executable in the build host's spelling; null for a local build. */
    val remoteExecutablePath: String?,
    /** The directory the program runs in, in the build host's spelling. */
    val runDirectoryPath: String,
    /** The run environments the model recorded for this target; null on the query path. */
    val runenvs: XMakeModelRunenvs? = null,
    /** The arguments the target declares via add_runargs; empty on the query path. */
    val runargs: List<String> = emptyList(),
)

private fun resolveDebugTarget(state: XMakeDebugState, output: String, project: Project): DebugTarget {
    val targetOutputLines = "__begin__([\\s\\S]*?)__end__".toRegex()
        .find(output.trim())
        ?.groupValues
        ?.get(1)
        ?.trim()
        ?.lineSequence()
        ?.map(String::trim)
        ?.filter(String::isNotEmpty)
        ?.toList()
        .orEmpty()

    val targetPath = targetOutputLines.firstOrNull()
        ?: throw ExecutionException("Could not determine the executable path for ${state.targetName}")

    // The query already ran on the build host: its paths are host paths, not local ones.
    val hostBase = state.targetPathCommand.workingDirectory
    val hostExecutable = absoluteHostPath(targetPath, hostBase)
    val hostRunDirectory = targetOutputLines.getOrNull(1)
        ?.let { absoluteHostPath(it, hostBase) }
        ?: parentHostPath(hostExecutable)

    return debugTarget(state.targetPathCommand.toolkit, project, hostExecutable, hostRunDirectory)
}

/** Resolves the debug target from the last generated workspace model. A missing target,
 *  a target without an executable, or an output this machine cannot see falls back to
 *  the xmake query. */
private fun resolveModelDebugTarget(state: XMakeDebugState, project: Project): DebugTarget? {
    val model = project.linkedProjectModel() ?: return null
    // "default" has no target entry of its own: targetpath.lua resolves it to the
    // first binary target that did not opt out with set_default(false).
    val target = model.targets.firstOrNull { it.name == state.targetName }
        ?: if (state.targetName == DEFAULT_TARGET) {
            model.targets.firstOrNull { it.kind == "binary" && it.default != false }
        } else {
            null
        }
        ?: return null
    val targetFile = target.targetfile?.takeIf(String::isNotBlank) ?: return null
    val hostBase = model.project.dir.ifBlank { state.targetPathCommand.workingDirectory }
    val hostExecutable = absoluteHostPath(targetFile, hostBase)
    val hostRunDirectory = target.rundir?.takeIf(String::isNotBlank)
        ?.let { absoluteHostPath(it, hostBase) }
        ?: parentHostPath(hostExecutable)
    return runCatching {
        debugTarget(
            state.targetPathCommand.toolkit,
            project,
            hostExecutable,
            hostRunDirectory,
            model.project.dir,
        ).copy(runenvs = target.runenvs, runargs = target.runargs)
    }.onSuccess {
        Log.info("Resolved the debug target '${state.targetName}' from the workspace model: $hostExecutable")
    }.onFailure {
        Log.info(
            "The workspace model target ${state.targetName} is not usable at $hostExecutable " +
                "(${it.message}); falling back to the target path query",
        )
    }.getOrNull()
}

/** A path inside the toolkit's distribution as this machine reaches it: through the mount or
 *  through the distribution's share, whichever the distribution answers. */
private fun Toolkit.fileOnThisMachine(wslPath: String): File =
    File(host.requireWslDistribution().getWindowsPath(wslPath))

/** Applies the per-host visibility rules to one build-host path pair. [remoteRoot] is
 *  the project directory the SSH mapper uses; the model names its own. */
private fun debugTarget(
    toolkit: Toolkit,
    project: Project,
    hostExecutable: String,
    hostRunDirectory: String,
    remoteRoot: String? = null,
): DebugTarget = when (toolkit.host.type) {
    ToolkitHostType.LOCAL -> {
        val executableFile = File(hostExecutable)
        if (!executableFile.isFile) throw ExecutionException("Target executable not found: $hostExecutable")
        val runDirectory = File(hostRunDirectory)
        if (!runDirectory.isDirectory) {
            throw ExecutionException("Target run directory not found: $hostRunDirectory")
        }
        DebugTarget(executableFile.absoluteFile, null, runDirectory.absolutePath)
    }

    ToolkitHostType.WSL -> {
        val executableFile = toolkit.fileOnThisMachine(hostExecutable)
        if (!executableFile.isFile) throw ExecutionException("Target executable not found: $hostExecutable")
        val runDirectory = toolkit.fileOnThisMachine(hostRunDirectory)
        if (!runDirectory.isDirectory) {
            throw ExecutionException("Target run directory not found: $hostRunDirectory")
        }
        DebugTarget(executableFile.absoluteFile, hostExecutable, hostRunDirectory)
    }

    ToolkitHostType.SSH -> {
        // The build output stays on the remote host and its debugger reads it there;
        // the mapper supplies the local path in the synced tree for the model state.
        val root = remoteRoot?.takeIf(String::isNotBlank)
            ?: project.xmakeProjectDirectories.resolveProjectDirectory(toolkit)
        val mapper = RemotePathMapper.forToolkit(toolkit, root, project)
        val localExecutable = mapper.toLocal(Path.of(hostExecutable))
            ?: throw ExecutionException(
                "The target $hostExecutable is outside the synced project directory " +
                    "($root); sync the project to the SSH host before debugging.",
            )
        DebugTarget(localExecutable.toFile(), hostExecutable, hostRunDirectory)
    }
}

/** Joins a path the compiler reported with the directory the command ran in, keeping
 *  the host's own spelling (a POSIX path is absolute even on Windows). */private fun absoluteHostPath(path: String, base: String): String {
    val normalized = path.replace('\\', '/')
    if (normalized.startsWith("/") || WINDOWS_ABSOLUTE.containsMatchIn(normalized)) return path
    return base.trimEnd('/', '\\') + "/" + normalized
}

private fun parentHostPath(path: String): String {
    val normalized = path.replace('\\', '/').trimEnd('/')
    val parent = normalized.substringBeforeLast('/', "")
    return when {
        parent.isEmpty() -> normalized
        parent.matches(DRIVE_ROOT) -> "$parent/"
        else -> parent
    }
}

private val WINDOWS_ABSOLUTE = Regex("^[A-Za-z]:/")
private val DRIVE_ROOT = Regex("^[A-Za-z]:$")

internal const val EMPTY_DAP_DRIVER_PATH_MESSAGE =
    "The configured DAP driver path is empty. " +
        "Enter the path to lldb-dap or a DAP-capable GDB in the debug configuration, or enable auto-detection."
private suspend fun resolveDapDriver(project: Project, state: XMakeDebugState): XMakeDebugDriver.Dap {
    val driverPath = if (state.dapDriverAutoDetect) {
        DapDriverDetector.findBestDriver()?.path.orEmpty()
    } else {
        state.configuredDapDriverPath.trim().ifEmpty {
            // checkConfiguration usually rejects an empty path before launch; dumb-mode and
            // settings-less launches skip that check, so guard here with the same message.
            throw ExecutionException(EMPTY_DAP_DRIVER_PATH_MESSAGE)
        }
    }
    if (driverPath.isBlank()) {
        throw ExecutionException(
            "No DAP driver found. Install lldb-dap or a GDB with DAP support, " +
            "or specify a custom path in the debug configuration.",
        )
    }
    val info = DapDriverDetector.resolve(driverPath)
        ?: throw ExecutionException("Invalid DAP driver path: $driverPath")
    if (info.type == DapDriverType.GDB && info.support !is DapSupport.Supported) {
        notifyGdbDapUnavailable(project, info)
        throw ExecutionException(
            if (info.support is DapSupport.Unsupported) {
                "GDB does not support DAP: ${info.path}"
            } else {
                "Could not verify GDB DAP support: ${info.path}"
            }
        )
    }
    return XMakeDebugDriver.Dap(info, state.launchConfiguration)
}

private fun notifyGdbDapUnavailable(
    project: Project,
    driver: DapDriverInfo,
) {
    val (title, message) = when (val support = driver.support) {
        is DapSupport.Unsupported -> "GDB does not support DAP" to (
            "The selected GDB does not support Debug Adapter Protocol (DAP).<br/>" +
                "${StringUtil.escapeXmlEntities(support.reason)}<br/><br/>" +
                "Use a GDB build with DAP support or lldb-dap, then retry.<br/><br/>" +
                "driver=${StringUtil.escapeXmlEntities(driver.path)}"
            )
        is DapSupport.Unverified -> "Could not verify GDB DAP support" to (
            "Starting the DAP interpreter of the selected GDB failed or timed out.<br/>" +
                "Run '${StringUtil.escapeXmlEntities(GdbSupportDetector.detectionCommand(driver.path))}' in a terminal to check the driver directly.<br/><br/>" +
                "driver=${StringUtil.escapeXmlEntities(driver.path)}<br/><br/>${StringUtil.escapeXmlEntities(support.diagnostics)}"
            )
        DapSupport.Supported -> return
    }
    project.notify(title, message)
}

private val warnedBuildModes = ConcurrentHashMap.newKeySet<String>()

private fun warnAboutBuildMode(project: Project, buildMode: String) {
    if (buildMode in setOf("debug", "releasedbg")) return
    if (!warnedBuildModes.add(buildMode)) return

    project.notify(
        "Debug symbols may be missing",
        "The current build mode '<b>${StringUtil.escapeXmlEntities(buildMode)}</b>' may not contain debug symbols.<br/>" +
            "For a better debugging experience, consider using 'debug' or 'releasedbg' mode.<br/>" +
            "You can continue debugging, but some debugging features may be limited.",
        NotificationType.WARNING,
    )
}
