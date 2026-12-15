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

/** The switches for what is tried out before xmake itself supports it: one for each source
 *  whose answer is not a contract xmake publishes. */
@Service(Service.Level.APP)
@State(name = "XMakeExperimental", storages = [Storage("xmake.experimental.xml")])
class XMakeExperimentalSettings : PersistentStateComponent<XMakeExperimentalSettings.State> {

    data class State(
        /** Whether the call shapes transcribed from xmake-docs answer in the editor: parameter
         *  names and types, the values a string argument documents, the keys of a trailing table.
         *  On until xmake publishes parameter metadata of its own. */
        var documentedCalls: Boolean = true,
        /** Whether the parameter names the running xmake reflects answer in the editor, for the
         *  instance methods and the functions of its builtin modules. They are read from the
         *  binary in use, through debug functions xmake does not declare stable. */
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

    /** Stores the choice. Every xmake.lua that is open reads again, so that what the previous
     *  choice had drawn in it (the parameter names behind arguments) leaves the editor. */
    fun documentedCalls(enabled: Boolean) = change { it.copy(documentedCalls = enabled) }

    /** Stores the choice; open xmake.lua files read again, as for the documented calls. */
    fun reflectedParameters(enabled: Boolean) = change { it.copy(reflectedParameters = enabled) }

    private fun change(update: (State) -> State) {
        val next = update(myState)
        if (next == myState) return
        myState = next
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
