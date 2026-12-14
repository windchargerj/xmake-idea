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
 * @file        NativeModelSupport.kt
 *
 */

package io.xmake.native

import com.intellij.openapi.extensions.ExtensionPointName
import com.intellij.openapi.project.Project

private val EP_NAME = ExtensionPointName.create<NativeModelSupport>("io.xmake.nativeModelSupport")

/** Bridges the core module to the CLion-side native workspace: core consumers (the
 *  settings page, the file icon) ask whether the native model is linked instead of
 *  depending on the CLion integration module. */
interface NativeModelSupport {

    /** Whether a native XMake workspace currently owns the C/C++ model of [project]. */
    fun isLinked(project: Project): Boolean

    /** The target names of the last committed model of [project]; empty when the
     *  workspace is unlinked or has not committed a model yet. */
    fun targetNames(project: Project): Set<String>
}

/** Whether an implementation answers that the native XMake workspace is linked. */
val Project.hasNativeModel: Boolean
    get() = EP_NAME.extensionList.firstOrNull()?.isLinked(this) == true

/** The target names of the linked native workspace's last commit; empty when nothing
 *  is linked. */
val Project.nativeModelTargets: Set<String>
    get() = EP_NAME.extensionList.firstOrNull()?.targetNames(this) ?: emptySet()
