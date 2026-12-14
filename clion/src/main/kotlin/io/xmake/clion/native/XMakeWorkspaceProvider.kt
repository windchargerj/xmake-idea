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
 * @file        XMakeWorkspaceProvider.kt
 *
 */

package io.xmake.clion.native

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.jetbrains.cidr.project.workspace.CidrWorkspace
import com.jetbrains.cidr.project.workspace.CidrWorkspaceProvider

/** Admits the native XMake workspace through the platform extension point, the same
 *  registration the bundled compilation database, Meson, Makefile and PlatformIO
 *  workspaces use. */
class XMakeWorkspaceProvider : CidrWorkspaceProvider {

    override fun getWorkspace(project: Project): CidrWorkspace = project.service<XMakeWorkspace>()

    override fun loadWorkspace(project: Project) {
        project.service<XMakeWorkspace>().load(true)
    }
}
