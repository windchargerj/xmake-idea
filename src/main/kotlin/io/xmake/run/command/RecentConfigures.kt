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
package io.xmake.run.command

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFileManager
import io.xmake.project.directory.XMakeProjectDirectoryManager
import io.xmake.project.directory.isDescriptionVfsEvent
import io.xmake.project.directory.loadedDescriptionFiles
import io.xmake.project.profile.XMakeBuildProfileManager
import io.xmake.project.toolkit.ToolkitListener
import kotlinx.coroutines.CoroutineScope

/** The configure runs this project answered lately, and what makes them stale: a change of
 *  the build profile, the project directory, the toolkit, or a saved description file ends
 *  every recorded answer. The executor asks it to skip a configure that just succeeded.
 *  Answers are recorded by the executor and dropped from the bus and VFS threads,
 *  so every access takes [answered]'s monitor. */
internal class RecentConfigures(
    project: Project,
    parentScope: CoroutineScope,
) {
    /** When each configure signature last succeeded. */
    private val answered = HashMap<String, Long>()

    @Volatile
    var generation = 0L
        private set

    init {
        val connection = project.messageBus.connect(parentScope)
        connection.subscribe(
            XMakeBuildProfileManager.TOPIC,
            XMakeBuildProfileManager.Listener { invalidate() },
        )
        connection.subscribe(
            XMakeProjectDirectoryManager.TOPIC,
            XMakeProjectDirectoryManager.Listener { invalidate() },
        )
        connection.subscribe(
            ToolkitListener.TOPIC,
            ToolkitListener { invalidate() },
        )
        VirtualFileManager.getInstance().addAsyncFileListener(parentScope) { events ->
            val loaded = project.loadedDescriptionFiles
            if (events.any { isDescriptionVfsEvent(it, loaded) }) {
                invalidate()
            }
            null
        }
    }

    /** Whether [command] is the configure that just succeeded for the same inputs. */
    fun justSucceeded(command: XMakeCommand): Boolean = synchronized(answered) {
        val answeredAt = answered[signatureOf(command)] ?: return false
        System.currentTimeMillis() - answeredAt < REUSE_WINDOW_MS
    }

    /** Changes while the process was running also invalidate its pending result. */
    fun record(command: XMakeCommand, startedIn: Long) = synchronized(answered) {
        if (generation == startedIn) answered[signatureOf(command)] = System.currentTimeMillis()
    }

    private fun invalidate() = synchronized(answered) {
        generation++
        answered.clear()
    }

    private fun signatureOf(command: XMakeCommand): String =
        command.workingDirectory + "\u0000" + command.commandLine.environment[XMAKE_CONFIG_DIRECTORY_ENV] +
            "\u0000" + command.commandLine.commandLineString

    private companion object {
        /** How long a successful configure answers a repeat of the same command. The window
         *  only has to cover one user action (build, target switch, model reload), not a
         *  long stretch: every invalidation ends it. */
        const val REUSE_WINDOW_MS: Long = 15_000
    }
}
