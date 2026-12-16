package io.xmake.lang.xmake.language

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.ProjectManager
import com.intellij.util.FileContentUtilCore

/** Controls the experimental sources of call metadata. */
@Service(Service.Level.APP)
@State(name = "XMakeExperimental", storages = [Storage("xmake.experimental.xml")])
class XMakeExperimentalSettings : PersistentStateComponent<XMakeExperimentalSettings.State> {

    data class State(
        /** Use xmake-docs for signatures, argument values and option keys. */
        var documentedCalls: Boolean = true,
        /** Read parameter names through the runtime's unstable debug API. */
        var reflectedParameters: Boolean = true,
    )

    @Volatile
    private var myState = State()

    /** A copy, because the platform serializes it on another thread than the one that changes it. */
    override fun getState(): State = myState.copy()

    override fun loadState(state: State) {
        myState = state.copy()
    }

    val documentedCalls: Boolean
        get() = myState.documentedCalls

    val reflectedParameters: Boolean
        get() = myState.reflectedParameters

    fun documentedCalls(enabled: Boolean) = change { it.copy(documentedCalls = enabled) }

    fun reflectedParameters(enabled: Boolean) = change { it.copy(reflectedParameters = enabled) }

    private fun change(update: (State) -> State) {
        val next = update(myState)
        if (next == myState) return
        myState = next

        // Reparse open files to clear stale parameter hints.
        ApplicationManager.getApplication().invokeLater({
            for (project in ProjectManager.getInstance().openProjects) {
                if (project.isDisposed) continue
                val files = FileEditorManager.getInstance(project).openFiles.filter { it.fileType === XMakeFileType }
                if (files.isNotEmpty()) {
                    FileContentUtilCore.reparseFiles(files)
                }
            }
        }, ModalityState.nonModal())
    }

    companion object {
        fun getInstance(): XMakeExperimentalSettings = ApplicationManager.getApplication().service()
    }
}
