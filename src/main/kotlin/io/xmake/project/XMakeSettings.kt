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
 */

package io.xmake.project

import com.intellij.openapi.components.*
import com.intellij.openapi.project.Project

@Service(Service.Level.PROJECT)
@State(name = "XMakeSettings", storages = [Storage("xmake.xml")])
class XMakeSettings : PersistentStateComponent<XMakeSettings.State> {
    data class State(
        var compileCommandsPath: String = "",
        var autoUpdateCompileCommands: Boolean = true,
        var autoLinkCompilationDatabase: Boolean = true,
        var catalogRefreshTrigger: XMakeCatalogRefreshTrigger = XMakeCatalogRefreshTrigger.EVERY_CHANGE,
    )

    private var myState = State()

    override fun getState(): State = myState.copy()

    override fun loadState(state: State) {
        myState = state.copy()
    }

    fun compileCommandsPath(path: String) =
        update { it.copy(compileCommandsPath = path) }

    fun autoUpdateCompileCommands(enabled: Boolean) =
        update { it.copy(autoUpdateCompileCommands = enabled) }

    fun autoLinkCompilationDatabase(enabled: Boolean) =
        update { it.copy(autoLinkCompilationDatabase = enabled) }

    fun catalogRefreshTrigger(trigger: XMakeCatalogRefreshTrigger) =
        update { it.copy(catalogRefreshTrigger = trigger) }

    private fun update(transform: (State) -> State) {
        myState = transform(myState)
    }

    companion object {
        fun getInstance(project: Project): XMakeSettings =
            project.serviceOrNull() ?: error("Failed to get XMakeSettings for $project")
    }
}

val Project.xmakeSettings: XMakeSettings.State
    get() = XMakeSettings.getInstance(this).state

/** When the IDE asks xmake again for the apis and policies it offers in an xmake.lua. */
enum class XMakeCatalogRefreshTrigger {
    /** Whenever the toolkit, the project directory, the build profile or the description
     *  changed: the root xmake.lua or a file an `includes` loads was saved, or a `.lua` file
     *  appeared, moved or went where the description's files are. */
    EVERY_CHANGE,

    /** Whenever one of those changed but the description: each refresh runs xmake, and a
     *  description is saved far more often than it changes what xmake loads. The settings
     *  page's "Refresh Now" asks at any time. */
    EXCEPT_SCRIPT_CHANGES;

    fun refreshesOn(change: XMakeInfoChange): Boolean =
        this == EVERY_CHANGE || change != XMakeInfoChange.PROJECT_SCRIPT
}
