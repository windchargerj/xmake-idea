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
 * Copyright (C) 2015-present, XMake Open Source Community.
 *
 * @file        XMakeProjectFileMenuActionGroup.kt
 *
 */

package io.xmake.clion.native

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import io.xmake.icons.XMakeIcons
import io.xmake.project.directory.hasXMakeProjectDirectorySource

/** The xmake.lua context-menu section, shaped like CLion's own CMake block: a separator
 *  and the Link/Unlink pair in one section near the top of the popup. Both entries gate
 *  themselves on the targeted xmake.lua file, so the section stays on that file even
 *  where the group's own update never runs; this mirrors the Tools menu, icons included. */
class XMakeProjectFileMenuActionGroup : DefaultActionGroup() {

    init {
        addSeparator()
        add(XMakeAttachProjectAction().apply {
            templatePresentation.text = "Link XMake Project"
            templatePresentation.description =
                "Import the xmake project model of this xmake.lua as a native CLion workspace"
            templatePresentation.icon = XMakeIcons.LINK
        })
        add(XMakeDetachProjectAction().apply {
            templatePresentation.text = "Unlink XMake Project"
            templatePresentation.description =
                "Detach the native xmake workspace so CMake or another project model can " +
                    "load the project"
            templatePresentation.icon = XMakeIcons.UNLINK
        })
        addSeparator()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        // Hides the whole section early; each entry re-checks the file independently.
        event.presentation.isVisible = event.xmakeLuaFile() != null &&
                event.project?.hasXMakeProjectDirectorySource == true
    }
}
