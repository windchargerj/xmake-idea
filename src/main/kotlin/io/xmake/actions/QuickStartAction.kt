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
 * @file        QuickStartAction.kt
 *
 */
package io.xmake.actions

import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import io.xmake.project.directory.hasRootXMakeLuaCached
import io.xmake.project.directory.hasXMakeProjectDirectorySource
import io.xmake.project.toolkit.ToolkitManager
import io.xmake.run.command.xmakeExecutor
import io.xmake.utils.cli.XMAKE_CREATE_TIMEOUT
import io.xmake.utils.cli.XMakeCreateException
import io.xmake.utils.cli.runCreate
import io.xmake.utils.cli.xmake
import io.xmake.utils.cli.xmakeCreateFailure
import io.xmake.utils.execute.failureDetail
import io.xmake.utils.notify
import io.xmake.utils.path.WorkingDirectoryResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class QuickStartAction : XMakeProjectAction() {

    override fun update(e: AnActionEvent) {
        val project = e.project
        if (project == null) {
            e.presentation.isEnabledAndVisible = false
            return
        }
        e.presentation.isVisible = !project.hasXMakeProjectDirectorySource
        e.presentation.isEnabled = !project.hasRootXMakeLuaCached
    }

    override fun execute(project: Project) {
        FileDocumentManager.getInstance().saveAllDocuments()
        if (project.hasRootXMakeLuaCached) return

        val toolkit = ToolkitManager.getInstance().defaultRunnableToolkit(project)
        val projectDirectoryPath = project.basePath ?: return
        val resolvedProjectDirectoryPath = WorkingDirectoryResolver.resolve(project, projectDirectoryPath, toolkit)
        val commandLine = xmake(toolkit).create(".").apply {
            withWorkDirectory(resolvedProjectDirectoryPath)
        }

        project.xmakeExecutor.submit {
            try {
                val result = commandLine.runCreate(project, XMAKE_CREATE_TIMEOUT)
                if (result.exitCode == 0) {
                    onQuickStartCreated(project)
                } else {
                    val output = failureDetail((result.stdOut + result.stdErr).trim())
                        .takeLast(BALLOON_OUTPUT_LENGTH)
                    project.notify(
                        CREATE_FAILED_TITLE,
                        StringUtil.escapeXmlEntities(xmakeCreateFailure(result.exitCode, output))
                            .replace("\n", "<br/>") +
                                "<br/>Fix the reported problem and run Quick Start again.",
                    )
                }
            } catch (e: XMakeCreateException.NotStarted) {
                project.notify(
                    CREATE_FAILED_TITLE,
                    StringUtil.escapeXmlEntities(e.message ?: "xmake create failed") +
                            " Check the XMake toolkit settings.",
                )
            } catch (e: XMakeCreateException.TimedOut) {
                project.notify(
                    CREATE_FAILED_TITLE,
                    StringUtil.escapeXmlEntities(e.message ?: "xmake create failed") +
                            ". Check the XMake toolkit and retry.",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                project.notify(
                    CREATE_FAILED_TITLE,
                    StringUtil.escapeXmlEntities(xmakeCreateFailure(e.message ?: "an unknown error", toolkit.path)) +
                            " Check the XMake toolkit settings.",
                )
            }
        }
    }

    private suspend fun onQuickStartCreated(project: Project) {
        project.notify(
            "XMake project created",
            "xmake create completed successfully",
            NotificationType.INFORMATION,
        )
        project.basePath
            ?.let { withContext(Dispatchers.IO) { LocalFileSystem.getInstance().findFileByPath(it) } }
            ?.let { VfsUtil.markDirtyAndRefresh(true, true, true, it) }
    }

    private companion object {
        private const val BALLOON_OUTPUT_LENGTH = 600
        private const val CREATE_FAILED_TITLE = "XMake create failed"
    }
}
