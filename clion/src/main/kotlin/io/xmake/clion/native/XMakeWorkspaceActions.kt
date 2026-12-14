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
 * @file        XMakeWorkspaceActions.kt
 *
 */

package io.xmake.clion.native

import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.components.service
import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import io.xmake.utils.notify
import io.xmake.project.directory.hasXMakeProjectDirectorySource

/** The lifecycle actions of the native XMake workspace share this cheap availability
 *  check: a workspace the project never created stays unavailable, so action updates
 *  never instantiate it. */
abstract class XMakeWorkspaceAction : AnAction() {

    /** Whether the action makes sense for the workspace's current state. */
    protected abstract fun isEnabled(workspace: XMakeWorkspace): Boolean

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    final override fun update(event: AnActionEvent) {
        val project = event.project ?: return
        event.presentation.isEnabledAndVisible = project.hasXMakeProjectDirectorySource
        event.presentation.isEnabled = project.serviceIfCreated<XMakeWorkspace>()
            ?.let(::isEnabled) == true
    }
}

/** Detaches the native XMake workspace; the compilation database becomes the resolve
 *  model again. Runs on a pooled thread like the linking action. */
class XMakeUnlinkProjectAction : XMakeWorkspaceAction() {

    override fun isEnabled(workspace: XMakeWorkspace): Boolean = workspace.isLinked

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        object : Task.Backgroundable(project, "Unlinking the XMake project model", true) {
            override fun run(indicator: ProgressIndicator) {
                project.service<XMakeWorkspace>().unlinkProject()
            }

            override fun onThrowable(error: Throwable) {
                project.notify(
                    "XMake project model",
                    "Unlinking the native XMake workspace failed: ${error.message}",
                    NotificationType.ERROR,
                )
            }
        }.queue()
    }
}

/** Regenerates and commits the project model without waiting for a change trigger. */
class XMakeReloadModelAction : XMakeWorkspaceAction() {

    override fun isEnabled(workspace: XMakeWorkspace): Boolean = workspace.isLinked

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        object : Task.Backgroundable(project, "Updating the XMake project model", true) {
            override fun run(indicator: ProgressIndicator) {
                project.service<XMakeWorkspace>().reloadNow()
            }

            override fun onThrowable(error: Throwable) {
                project.notify(
                    "XMake project model",
                    "Reloading the XMake project model failed: ${error.message}",
                    NotificationType.ERROR,
                )
            }
        }.queue()
    }
}
