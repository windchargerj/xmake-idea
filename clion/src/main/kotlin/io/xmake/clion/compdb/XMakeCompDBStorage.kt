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

import com.intellij.openapi.application.PathManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import io.xmake.run.command.COMPILE_COMMANDS_FILE_NAME
import java.nio.file.Files
import java.nio.file.Paths

private val Log = Logger.getInstance("io.xmake.clion.compdb.XMakeCompDBStorage")

/** Drops the compilation database storage of a build that drove one of this
 *  plugin's compiler kinds. The storage serializes a resolve configuration by
 *  kind class name, the external system class loader cannot restore a
 *  third-party kind class on the next start, and the failed restore reports a
 *  startup error; dropping the storage after the last save keeps the next start
 *  clean, and the project re-imports in its place. Builds without a claimed
 *  compiler keep their cache. */
internal fun dropCompilationDatabaseStorageIfClaimed(project: Project) {
    // The claim marker is exact: it is written by the resolver that supplied a
    // third-party kind. The artifact heuristic remains for storages written
    // before the marker existed; it cannot recognize armclang (the document
    // contains "clang"), so it is only a fallback.
    if (!wasCompilerClaimed(project) && !artifactNamesAClaimedCompiler(project)) return
    // The storage directory is named "<sanitized project name>.<location hash>";
    // the hash is exact and survives a sanitized name, while a bare name prefix
    // would also match another project whose name begins with this one.
    val projectsDir = PathManager.getSystemDir().resolve("projects")
    if (!Files.isDirectory(projectsDir)) return
    val suffix = "." + project.locationHash
    var dropped = false
    Files.list(projectsDir).use { dirs ->
        dirs.filter { it.fileName.toString().endsWith(suffix) }.forEach { dir ->
            val storage = dir.resolve("external_build_system").resolve("project.dat")
            if (Files.deleteIfExists(storage)) {
                dropped = true
                Log.info("Dropped the compilation database storage of a claimed build: $storage")
            }
        }
    }
    if (dropped) clearClaimedCompiler(project)
}

/** Whether the artifact recorded at startup names a compiler this plugin would
 *  claim. The recorded path is used because the project's services are gone by
 *  the time the disposer runs; a project that never recorded one falls back to
 *  the default artifact location. */
private fun artifactNamesAClaimedCompiler(project: Project): Boolean {
    val artifact = recordedArtifactPath(project)?.let { Paths.get(it) }
        ?: project.basePath?.let { Paths.get(it, COMPILE_COMMANDS_FILE_NAME) }
        ?: return false
    if (!Files.isRegularFile(artifact)) return false
    val commands = runCatching { Files.readString(artifact) }.getOrNull() ?: return false
    return claimedCompilerIn(commands)
}
