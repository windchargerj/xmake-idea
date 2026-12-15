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
 * @file        XMakeProjectViewNodeDecorator.kt
 *
 */

package io.xmake.project.view

import com.intellij.icons.AllIcons
import com.intellij.ide.projectView.PresentationData
import com.intellij.ide.projectView.ProjectViewNode
import com.intellij.ide.projectView.ProjectViewNodeDecorator
import com.intellij.ui.LayeredIcon
import io.xmake.icons.XMakeIcons
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME
import io.xmake.native.hasNativeModel

/** Marks a linked project's xmake.lua in the project tree only: the editor tab and every
 *  other surface keep the plain brand icon, the way the platform marks source roots in
 *  the tree rather than in tabs. The base is the dedicated [XMakeIcons.XMAKE] —
 *  the same mark with its content at 90% of the canvas, so the platform badge layered
 *  on top (AllIcons.Modules.SourceRootFileLayer, exactly like CLion's
 *  CMakeResourceFileNodeDecorator) never covers the blades. */
class XMakeProjectViewNodeDecorator : ProjectViewNodeDecorator {

    override fun decorate(node: ProjectViewNode<*>, data: PresentationData) {
        val file = node.virtualFile ?: return
        if (!file.name.equals(XMAKE_LUA_FILE_NAME, ignoreCase = true)) return
        val project = node.project
        if (!project.hasNativeModel) return
        if (data.getIcon(false) == null) return
        data.setIcon(LayeredIcon(XMakeIcons.XMAKE, AllIcons.Modules.SourceRootFileLayer))
    }
}
