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
 * @file        XMakeModelPaths.kt
 *
 */

package io.xmake.clion.native

import com.intellij.openapi.project.Project
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.run.command.RemotePathMapper
import io.xmake.run.command.XMakeModel
import io.xmake.run.command.projectModelToolkit
import io.xmake.utils.path.drvfsToWindows
import java.io.File
import java.nio.file.Path

/** The local directory the model's relative paths resolve against. A WSL project
 *  directory (/mnt/<drive>/...) maps to its drive spelling: the platform's
 *  getWindowsPath falls back to a wsl.localhost UNC when the mount root cannot be
 *  resolved (a junctioned IDE home does that), and CLion treats such a UNC as
 *  "unknown sources" rather than project content. */
internal fun modelBaseDirectory(model: XMakeModel, mapper: RemotePathMapper): File? {
    val projectDir = model.project.dir
    if (projectDir.startsWith("/mnt/")) {
        return File(drvfsToWindows(projectDir))
    }
    return mapper.toLocal(Path.of(projectDir))?.toFile()
}

/** The working directory of the compile commands in the host's spelling: the local
 *  base for a local build, the project's own path where the compiler runs otherwise
 *  (drvfs or the remote host). CLion's host layer normalizes the separators and
 *  patches it into the distribution or the remote file system. */
internal fun buildWorkingDirectory(project: Project, model: XMakeModel, localBase: File): File {
    val toolkit = project.projectModelToolkit()
    return when {
        toolkit == null || toolkit.host.type == ToolkitHostType.LOCAL -> localBase
        // CLion's WSL environment maps a Windows directory into the distribution;
        // a drvfs path spelled as /mnt/... would reach clangd as \mnt\...
        toolkit.host.type == ToolkitHostType.WSL -> localBase
        else -> File(model.project.dir)
    }
}

/** Resolves a model path to a locally readable file. A relative path (the model's
 *  own source spelling) resolves against the already-local [base] directory; only an
 *  absolute path needs the toolkit's remote-path mapper (system headers). */
internal fun localFile(base: File, path: String, mapper: RemotePathMapper): File? {
    val raw = Path.of(path)
    val resolved = if (raw.isAbsolute) {
        mapper.toLocal(raw)
    } else {
        runCatching { base.toPath().resolve(path) }.getOrNull()
    }
    return resolved?.toFile()?.let { runCatching { it.canonicalFile }.getOrDefault(it) }
}

/** The mapper turning model paths into locally readable ones: identity for a local
 *  build, drvfs/wsl.localhost for WSL, and the local sync copy for SSH. */
internal fun modelPathMapper(project: Project): RemotePathMapper? {
    val toolkit = project.projectModelToolkit() ?: return null
    val remoteRoot = runCatching { project.xmakeProjectDirectories.resolveProjectDirectory(toolkit) }
        .getOrNull() ?: return null
    return RemotePathMapper.forToolkit(toolkit, remoteRoot, project)
}
