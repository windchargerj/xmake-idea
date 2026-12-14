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
 * @file        XMakeLinkSuggestionActivity.kt
 *
 */

package io.xmake.clion.native

import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import io.xmake.project.directory.XMakeProjectDirectoryResolutionService
import io.xmake.project.directory.hasRootXMakeLuaCached
import io.xmake.project.directory.hasXMakeProjectDirectorySource

private const val SUGGESTION_GROUP = "XMake.NotificationGroup"

/** When a project opens with a root xmake.lua and nothing linked, the user should not
 *  have to find a Tools menu entry: the link is offered where the project opens, the
 *  way CMake offers loading its project. */
class XMakeLinkSuggestionActivity : ProjectActivity {

    override suspend fun execute(project: Project) {
        project.getService(XMakeProjectDirectoryResolutionService::class.java)
            ?.awaitInitialResolution()
        if (project.isDisposed) return
        if (project.hasLinkedWorkspace) return
        if (!project.hasXMakeProjectDirectorySource || !project.hasRootXMakeLuaCached) return

        val notification = NotificationGroupManager.getInstance()
            .getNotificationGroup(SUGGESTION_GROUP)
            .createNotification(
                "XMake project detected",
                "This project has a root <b>xmake.lua</b>. Link it to use the native XMake " +
                    "project model (targets, toolchains, environments).",
                NotificationType.INFORMATION,
            )
            .addAction(
                NotificationAction.createSimple("Link XMake Project") {
                    val root = project.xmakeModelProjectRoot(null) ?: return@createSimple
                    project.linkNativeModel(root)
                },
            )
        notification.notify(project)
    }
}
