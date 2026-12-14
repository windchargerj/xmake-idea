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
 * @file        XMakeProjectModel.kt
 *
 */

package io.xmake.run.command

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import io.xmake.build.XMakeBuildTask
import io.xmake.build.XMakeBuildTaskExecution
import io.xmake.native.hasNativeModel
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.run.target.activeOrSingleXMakeBuildProfile
import io.xmake.utils.execute.createProcess
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val modelLog = logger<XMakeModel>()

/** The model file name inside the profile directory; the file describes the project
 *  model of one build profile (targets, configuration, toolchains, per-file commands). */
const val XMAKE_MODEL_FILE_NAME = "project-model.json"

/** The build profile the native project model uses: the selected, or the only, profile. */
fun Project.projectModelProfile(): XMakeBuildProfile? = activeOrSingleXMakeBuildProfile

/** The toolkit the model generation runs on, or null when the profile has none. */
fun Project.projectModelToolkit(): io.xmake.project.toolkit.Toolkit? =
    projectModelProfile()?.resolveToolkit(this)?.takeIf { it.isAvailable }

/** The local copy of an SSH profile's model: fetched beside the sources in the
 *  project's local sync directory, in the same profile layout. */
private fun Project.localModelFilePath(): Path? = runCatching {
    val profile = projectModelProfile() ?: return null
    Path.of(
        xmakeProjectDirectories.resolveLocalSyncDirectory(),
        ".idea", "xmake", "profiles", profile.id, XMAKE_MODEL_FILE_NAME,
    )
}.getOrNull()

/** The last generated model of the active profile, when its file is locally readable.
 *  Consumers that run before a reload (the debugger, for example) can use the model
 *  already on disk instead of asking xmake again. */
fun Project.linkedProjectModel(): XMakeModel? {
    if (!hasNativeModel) return null
    val profile = projectModelProfile() ?: return null
    val path = readableModelPath(projectModelToolkit()?.host, xmakeCommands(profile).modelOutputPath)
        ?: return null
    if (!Files.isRegularFile(path)) return null
    // The automatic reload is debounced: a model older than the script it describes
    // would send the debugger to the previous executable.
    val script = runCatching {
        Path.of(xmakeProjectDirectories.resolveLocalSyncDirectory(), "xmake.lua")
    }.getOrNull()
    if (script != null && Files.isRegularFile(script) &&
        runCatching { Files.getLastModifiedTime(path) < Files.getLastModifiedTime(script) }.getOrDefault(false)
    ) {
        return null
    }
    return parseXMakeModel(path)
}

/** The project directory recorded by the last generated model, when it still holds a
 *  root xmake.lua. The recovery source for a project whose configured directory was
 *  lost (a wiped xmake.xml) or whose IDE root is only a wrapper around the real
 *  xmake project. */
fun Project.lastModelProjectDirectory(): String? {
    val profile = projectModelProfile() ?: return null
    val path = runCatching {
        readableModelPath(projectModelToolkit()?.host, xmakeCommands(profile).modelOutputPath)
    }.getOrNull() ?: return null
    if (!Files.isRegularFile(path)) return null
    val dir = parseXMakeModel(path)
        ?.project?.dir?.takeIf(String::isNotBlank)
        ?: return null
    return dir.takeIf { Files.isRegularFile(Path.of(dir, "xmake.lua")) }
}

/** The locally readable path of a model file: an SSH model is fetched into the local
 *  sync directory, a WSL one is read where its distribution keeps that path on this
 *  machine, a local one is already local. */
private fun Project.readableModelPath(host: ToolkitHost?, modelOutputPath: String): Path? =
    when (host?.type) {
        ToolkitHostType.SSH -> localModelFilePath()
        ToolkitHostType.WSL -> host?.requireWslDistribution()?.let { Path.of(it.getWindowsPath(modelOutputPath)) }
        else -> Path.of(modelOutputPath)
    }

/** Generates the project model of the selected build profile: a configure pass followed
 *  by the bundled exporter. Returns the locally readable model file, or null when the
 *  profile has no toolkit, the task failed or no model was written. */
suspend fun Project.generateProjectModel(): Path? = updateProjectModel { factory ->
    listOf(factory.createConfigure(), factory.createUpdateModel())
}

/** Exports the project model again without a configure pass: every `xmake lua` process
 *  re-reads xmake.lua and re-expands the file globs, so the exporter sees added and
 *  removed sources on its own. */
suspend fun Project.refreshProjectModel(): Path? = updateProjectModel { factory ->
    listOf(factory.createUpdateModel())
}

/** Runs [commands] with the selected profile's toolkit and returns the model they wrote. */
private suspend fun Project.updateProjectModel(commands: (XMakeCommandFactory) -> List<XMakeCommand>): Path? {
    val profile = projectModelProfile() ?: run {
        modelLog.info("Skipped the XMake project model generation: no XMake build profile is selected")
        return null
    }
    val factory = xmakeCommands(profile)
    val task: Deferred<Unit> = xmakeExecutor.submit {
        XMakeBuildTaskExecution.run(
            this@updateProjectModel,
            XMakeBuildTask(
                presentableName = "Update the XMake project model for '${profile.name}'",
                commands = commands(factory),
            ),
        )
    }
    task.await()

    if (factory.toolkit.host.type != ToolkitHostType.SSH) {
        val model = readableModelPath(factory.toolkit.host, factory.modelOutputPath)
        if (model == null || !Files.isRegularFile(model)) {
            modelLog.warn("The XMake project model was not written to " + factory.modelOutputPath)
            return null
        }
        return model
    }

    // SSH: the model lives on the remote host; fetch it into the local sync directory.
    val local = localModelFilePath() ?: return null
    val content = fetchRemoteText(factory, factory.modelOutputPath) ?: return null
    return withContext(Dispatchers.IO) {
        runCatching {
            Files.createDirectories(local.parent)
            Files.writeString(local, content)
            local.takeIf { Files.isRegularFile(it) }
        }.onFailure { modelLog.warn("Could not store the fetched project model at $local", it) }.getOrNull()
    }
}

/** Reads a remote file through the toolkit host channel. */
private suspend fun fetchRemoteText(factory: XMakeCommandFactory, remotePath: String): String? =
    withContext(Dispatchers.IO) {
        runCatching {
            val commandLine = GeneralCommandLine("cat").withParameters(remotePath)
            val process = commandLine.createProcess(factory.toolkit)
            val text = process.inputStream.bufferedReader().use { it.readText() }
            if (!process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly()
                error("cat did not finish within 10s")
            }
            check(process.exitValue() == 0) { "cat exited with " + process.exitValue() }
            text
        }.onFailure {
            modelLog.warn("Could not fetch the remote project model $remotePath", it)
        }.getOrNull()
    }
