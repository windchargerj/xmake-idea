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
 * @author      ruki
 * @file        XMakeIcons.kt
 *
 */
package io.xmake.icons

import com.intellij.icons.AllIcons
import com.intellij.openapi.util.IconLoader
import javax.swing.Icon

object XMakeIcons {

    /** The brand mark everywhere except the tool window strip: the corrected colored
     *  icon has no `_dark` sibling, so it renders identically in both themes. The tool
     *  window keeps the theme-aware mono pair (XMakeToolWindow.svg) — that strip is
     *  the only surface that turns gray in the dark theme. */
    val XMAKE = load("/icons/XMake.svg")

    // the native-project actions: one outline family in the brand color
    val LINK = load("/icons/XMakeLink.svg")
    val RELOAD = load("/icons/XMakeReload.svg")
    val UNLINK = load("/icons/XMakeUnlink.svg")

    // target icon
    val TARGET = XMAKE

    // error icon
    val ERROR = AllIcons.General.Error

    // warning icon
    val WARNING = AllIcons.General.Warning

    private fun load(path: String): Icon = IconLoader.getIcon(path, XMakeIcons::class.java)

}
