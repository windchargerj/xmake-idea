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
 * @file        XMakeCompDBDetach.kt
 *
 */

package io.xmake.clion.compdb

import com.intellij.notification.NotificationType
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.jetbrains.cidr.lang.workspace.OCWorkspace
import com.jetbrains.cidr.project.workspace.CidrWorkspace
import com.jetbrains.cidr.project.workspace.OCRootsSynchronizer
import io.xmake.utils.notify
import kotlinx.coroutines.runBlocking
import java.io.File

private val Log = Logger.getInstance("io.xmake.clion.compdb.XMakeCompDBDetach")

/** Detaches the compilation database workspace. Removing the settings alone is not
 *  enough: `.idea/misc.xml` persists the workspace's own project directory, so it is
 *  linked again on every project open and keeps CMake's Load action disabled. The
 *  resolve configurations it committed are dropped, the workspace is unloaded and
 *  its persisted state is cleared. */
internal fun detachCompilationDatabase(project: Project, reason: String): Boolean {
    val workspace = runCatching {
        com.jetbrains.cidr.cpp.compdb.CompDBWorkspace.getInstance(project)
    }.getOrNull() ?: return false
    var detached = false
    var announced = false
    val settings = runCatching {
        com.jetbrains.cidr.cpp.compdb.settings.CompDBSettings.getInstance(project)
    }.getOrNull()
    val linked = runCatching {
        com.jetbrains.cidr.cpp.compdb.CompDBUtil.linkedProjectSettings(project)
    }.getOrNull().orEmpty()
    for (entry in linked) {
        val path = entry.externalProjectPath ?: continue
        val unlinked = runCatching { settings?.unlinkExternalProject(path) }.getOrNull() == true
        if (unlinked) {
            Log.info("Unlinked the compilation database project: $path")
            announced = true
        } else {
            Log.warn("Could not unlink the compilation database project: $path")
        }
    }
    val clientKey = runCatching { workspace.clientKey }.getOrNull()
    if (clientKey != null) {
        val configurations = runCatching {
            OCWorkspace.getInstance(project).getConfigurations(clientKey)
        }.getOrDefault(emptyList())
        if (configurations.isNotEmpty()) {
            removeClientConfigurations(project, clientKey)
            detached = true
        }
    }
    if (workspace.isLinked || workspace.wasLinkedBefore()) {
        runCatching { workspace.unload(true) }
            .onFailure { Log.warn("Could not unload the compilation database workspace", it) }
        // Clear the state the workspace would otherwise persist into .idea/misc.xml.
        runCatching { workspace.loadState(CidrWorkspace.State(null, null).createElement()) }
            .onFailure {
                Log.warn("Could not clear the compilation database workspace state", it)
            }
        // The database workspace contributes roots as well as configurations.
        runCatching {
            com.intellij.openapi.application.ApplicationManager.getApplication().invokeAndWait {
                com.intellij.openapi.application.ApplicationManager.getApplication().runWriteAction {
                    runCatching {
                        OCRootsSynchronizer.getInstance(project).updateRootsBlocking(
                            mapOf<CidrWorkspace, File?>(workspace to null),
                        )
                    }.onFailure {
                        Log.warn("Could not drop the compilation database roots", it)
                    }
                }
            }
        }
        detached = true
    }
    if (detached) {
        Log.info("Detached the compilation database workspace ($reason)")
    }
    if (announced) {
        project.notify(
            "Compilation database was unlinked",
            "The linked compilation database project was removed from the IDE because " +
                "the native XMake workspace owns the resolve model. The " +
                "<code>compile_commands.json</code> file itself was not deleted.",
            NotificationType.INFORMATION,
        )
    }
    return detached
}

/** Removes every resolve configuration committed under [clientKey] and contributes
 *  the change, so the files of that model lose their project-source marks. */
internal fun removeClientConfigurations(project: Project, clientKey: String) {
    val workspace = OCWorkspace.getInstance(project)
    val modifiable = workspace.getModifiableModel(clientKey)
    try {
        modifiable.setClientVersion(1)
        for (config in modifiable.configurations.toList()) {
            runCatching { modifiable.removeConfiguration(config) }
                .onFailure { Log.warn("Could not remove ${config.uniqueId}", it) }
        }
        modifiable.preCommit()
        runBlocking { modifiable.commitAndContribute() }
    } catch (error: Throwable) {
        Log.warn("Could not remove the resolve configurations of $clientKey", error)
    } finally {
        modifiable.dispose()
    }
}
