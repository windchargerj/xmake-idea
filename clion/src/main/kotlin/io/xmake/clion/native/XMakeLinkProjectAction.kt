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
 * @file        XMakeLinkProjectAction.kt
 *
 */

package io.xmake.clion.native

import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.components.service
import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import io.xmake.utils.path.drvfsToWindows
import io.xmake.project.directory.hasXMakeProjectDirectorySource
import io.xmake.run.command.projectModelToolkit
import io.xmake.utils.notify
import java.nio.file.Path

private val Log = logger<XMakeLinkProjectAction>()

/** Links the project into the native XMake workspace: from then on the resolve model
 *  comes from the generated project model (targets, toolchains, environments) committed
 *  straight into OCWorkspace. This action never reads compile_commands.json — the
 *  compilation database is only the fallback for projects that are not linked here.
 *
 *  The compilation database auto-link pauses while this workspace is linked. */
class XMakeLinkProjectAction : AnAction() {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        // Keep this cheap and context-free: it runs on the background update thread for
        // every menu render and for Find Action, where no VIRTUAL_FILE is available. The
        // project-directory source is cached and EDT-safe.
        val project = event.project ?: return
        if (!project.hasXMakeProjectDirectorySource) {
            event.presentation.isEnabledAndVisible = false
            return
        }
        event.presentation.isEnabledAndVisible = true
        // Link and Unlink are mutually exclusive: an already-linked root has nothing
        // to link; another root can still be linked (it re-links the workspace).
        val linked = project.serviceIfCreated<XMakeWorkspace>()?.linkedProjectDirectory()
        val root = project.xmakeModelProjectRoot(null)
        event.presentation.isEnabled = linked == null || root == null ||
                linked.normalize() != root.normalize()
    }

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        val root = project.xmakeModelProjectRoot(event.getData(CommonDataKeys.VIRTUAL_FILE)) ?: return
        project.linkNativeModel(root)
    }
}

/** The context-menu twin of the Tools action, on an xmake.lua file itself: linking
 *  works the way CMakeLists.txt attaches, from where the file lives. */
class XMakeAttachProjectAction : AnAction() {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        val project = event.project ?: return
        val file = event.xmakeLuaFile()
        event.presentation.isEnabledAndVisible =
            file != null && project.hasXMakeProjectDirectorySource
        if (file == null) return
        // A single workspace serves the project: linking another directory re-links it,
        // so the entry keeps working there; only the already-linked root disables.
        val root = project.xmakeModelProjectRoot(file)
        val linked = project.serviceIfCreated<XMakeWorkspace>()?.linkedProjectDirectory()
        event.presentation.isEnabled = root != null && root.normalize() != linked?.normalize()
    }

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        val root = project.xmakeModelProjectRoot(event.getData(CommonDataKeys.VIRTUAL_FILE)) ?: return
        project.linkNativeModel(root)
    }
}

/** The context-menu twin of the Tools unlink, on an xmake.lua file itself: like the
 *  attach twin, it lives only on that file and detaches the linked workspace from
 *  where the project model was attached. */
class XMakeDetachProjectAction : AnAction() {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        val project = event.project ?: return
        event.presentation.isEnabledAndVisible =
            event.xmakeLuaFile() != null && project.hasXMakeProjectDirectorySource
        // Only a linked workspace has something to detach.
        event.presentation.isEnabled = project.hasLinkedWorkspace
    }

    override fun actionPerformed(event: AnActionEvent) {
        event.project?.unlinkNativeModel()
    }
}

/** Links [root] and reloads its model in the background, the one flow every link
 *  entry point goes through. */
internal fun Project.linkNativeModel(root: Path) {
    // The model generation runs xmake on the profile toolkit, locally or on WSL/SSH.
    val toolkit = projectModelToolkit()
    if (toolkit == null) {
        notify(
            "XMake project model",
            "No available XMake toolkit for the selected profile, so the native model cannot be generated.",
            NotificationType.WARNING,
        )
        return
    }
    object : Task.Backgroundable(this, "Importing the XMake project model", true) {
        override fun run(indicator: ProgressIndicator) {
            this@linkNativeModel.service<XMakeWorkspace>().linkAndReload(root)
            notify(
                "XMake project model",
                "Linked ${root.fileName}: the model was generated and committed.",
                NotificationType.INFORMATION,
            )
        }

        override fun onThrowable(error: Throwable) {
            Log.warn("Could not link the native XMake workspace", error)
            notify(
                "XMake project model",
                "Linking the native XMake workspace failed: ${error.message}",
                NotificationType.ERROR,
            )
        }
    }.queue()
}

/** Detaches the native XMake workspace in the background, the one flow every unlink
 *  entry point goes through. */
internal fun Project.unlinkNativeModel() {
    object : Task.Backgroundable(this, "Unlinking the XMake project model", true) {
        override fun run(indicator: ProgressIndicator) {
            this@unlinkNativeModel.service<XMakeWorkspace>().unlinkProject()
        }

        override fun onThrowable(error: Throwable) {
            notify(
                "XMake project model",
                "Unlinking the native XMake workspace failed: ${error.message}",
                NotificationType.ERROR,
            )
        }
    }.queue()
}

/** The xmake.lua file this popup targets, or null when it opened on anything else.
 *  Every context-menu entry gates itself with this, so the entries stay on the file
 *  even where the enclosing group's update never runs. */
internal fun AnActionEvent.xmakeLuaFile(): VirtualFile? =
    getData(CommonDataKeys.VIRTUAL_FILE)
        ?.takeIf { it.name.equals(XMAKE_LUA_FILE_NAME, ignoreCase = true) }

/** The nearest directory of [file] (defaulting to the project root) that contains an
 *  xmake.lua, in local spelling. */
internal fun Project.xmakeModelProjectRoot(file: VirtualFile?): Path? {
    var current: VirtualFile? = file ?: projectRootFile()
    while (current != null) {
        if (current.isDirectory && current.findChild(XMAKE_LUA_FILE_NAME) != null) {
            return Path.of(drvfsToWindows(current.path))
        }
        current = current.parent
    }
    return null
}

/** The project root as a VirtualFile. findFileByPath wants a system-independent path,
 *  so the Windows base path goes through the NIO overload instead. */
internal fun Project.projectRootFile(): VirtualFile? {
    val root = basePath ?: return null
    val fileSystem = LocalFileSystem.getInstance()
    return runCatching { fileSystem.findFileByNioFile(Path.of(root)) }.getOrNull()
        ?: fileSystem.findFileByPath(root.replace('\\', '/'))
}

internal const val XMAKE_LUA_FILE_NAME: String = "xmake.lua"
