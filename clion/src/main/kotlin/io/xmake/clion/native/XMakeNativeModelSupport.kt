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
 * @file        XMakeNativeModelSupport.kt
 *
 */

package io.xmake.clion.native

import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.project.Project
import io.xmake.native.NativeModelSupport

/** Answers the core module's questions about the native workspace without letting core
 *  depend on the CLion integration module. */
class XMakeNativeModelSupport : NativeModelSupport {

    override fun isLinked(project: Project): Boolean = project.hasLinkedWorkspace

    override fun targetNames(project: Project): Set<String> =
        project.serviceIfCreated<XMakeWorkspace>()?.committedTargetNames() ?: emptySet()
}
