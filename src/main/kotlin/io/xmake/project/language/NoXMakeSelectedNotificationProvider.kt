package io.xmake.project.language

import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.EditorNotificationPanel
import com.intellij.ui.EditorNotificationProvider
import io.xmake.actions.EditXMakeBuildProfilesAction
import io.xmake.actions.editBuildProfilesActionText
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import java.util.function.Function
import javax.swing.JComponent

/** The banner of an xmake.lua while the last refresh failed because no build profile selects
 *  an xmake: the file then gets no completion and no checks, and nothing else in an editor
 *  says why. The catalog service has the editors' banners refreshed when that begins or ends. */
class NoXMakeSelectedNotificationProvider : EditorNotificationProvider, DumbAware {

    override fun collectNotificationData(project: Project, file: VirtualFile): Function<FileEditor, out JComponent?>? {
        if (!file.name.equals(XMAKE_LUA_FILE_NAME, ignoreCase = true)) return null
        val service = project.service<XMakeCatalogSource>()
        if (!service.editorsShowNoXmake()) return null
        return Function { fileEditor ->
            EditorNotificationPanel(fileEditor, EditorNotificationPanel.Status.Warning).apply {
                text(MESSAGE)
                createActionLabel(editBuildProfilesActionText(project), EditXMakeBuildProfilesAction.ID)
            }
        }
    }

    companion object {
        internal const val MESSAGE = "No build profile selects an xmake: this file gets no completion and no checks."

    }
}
