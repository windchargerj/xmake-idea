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
 * @file        XMakeProjectStatusProvider.kt
 *
 */

package io.xmake.clion.native

import com.intellij.clion.projectStatus.notifications.EditorNotificationWarningProvider
import com.intellij.clion.projectStatus.notifications.NotificationType
import com.intellij.clion.projectStatus.notifications.ProjectNotification
import com.intellij.clion.projectStatus.popup.ProjectFixesProvider
import com.intellij.clion.projectStatus.widget.Scope
import com.intellij.clion.projectStatus.widget.Status
import com.intellij.clion.projectStatus.widget.WidgetStatus
import com.intellij.clion.projectStatus.widget.WidgetStatusProvider
import com.intellij.notification.NotificationAction
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.components.service
import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME
import io.xmake.project.directory.hasXMakeProjectDirectorySource

/** The CMake-style project status surface, on xmake.lua files: the editor banner, the
 *  status-bar widget and the right-click fixes all read the same state — whether the
 *  native XMake workspace is linked. */
class XMakeProjectStatusProvider :
    EditorNotificationWarningProvider, ProjectFixesProvider, WidgetStatusProvider {

    private fun isRelevant(file: VirtualFile): Boolean =
        file.name.equals(XMAKE_LUA_FILE_NAME, ignoreCase = true)

    private fun linked(project: Project): Boolean = project.hasLinkedWorkspace

    private fun hasSource(project: Project): Boolean = project.hasXMakeProjectDirectorySource

    override suspend fun computeProjectNotification(project: Project, file: VirtualFile): ProjectNotification? {
        if (!isRelevant(file) || !hasSource(project) || linked(project)) return null
        return ProjectNotification(
            NotificationType.Warning,
            "This xmake.lua is not linked to the native XMake project model.",
            NOTIFICATION_KIND,
        )
    }

    override suspend fun collectFixes(
        project: Project,
        file: VirtualFile?,
        context: DataContext,
    ): List<AnAction> {
        if (file == null || !isRelevant(file) || !hasSource(project)) return emptyList()
        val workspace = project.serviceIfCreated<XMakeWorkspace>()
        val root = project.xmakeModelProjectRoot(file) ?: return emptyList()
        val linked = project.hasLinkedWorkspace &&
                workspace?.linkedProjectDirectory()?.normalize() == root.normalize()
        if (!linked) {
            return listOf(NotificationAction.createSimple("Link XMake Project") {
                project.linkNativeModel(root)
            })
        }
        return listOf(
            NotificationAction.createSimple("Reload XMake Project Model") {
                project.service<XMakeWorkspace>().reloadNow()
            },
            NotificationAction.createSimple("Unlink XMake Project") {
                project.service<XMakeWorkspace>().unlinkProject()
            },
        )
    }

    override suspend fun computeWidgetStatus(project: Project, file: VirtualFile?): WidgetStatus? {
        if (file == null || !isRelevant(file) || !hasSource(project)) return null
        val linked = linked(project)
        return XMakeWidgetStatus(
            if (linked) Status.OK else Status.Warning,
            "XMake project model: " + if (linked) "linked" else "not linked",
        )
    }

    private class XMakeWidgetStatus(
        override val status: Status,
        override val description: String,
    ) : WidgetStatus {
        override val scope: Scope = Scope.Project
        override val kind: String = WIDGET_KIND
    }

    private companion object {
        const val NOTIFICATION_KIND: String = "xmake.link"
        const val WIDGET_KIND: String = "xmake.model"
    }
}
