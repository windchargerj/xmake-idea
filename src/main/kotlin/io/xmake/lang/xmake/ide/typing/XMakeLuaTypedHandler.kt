package io.xmake.lang.xmake.ide.typing

import com.intellij.codeInsight.editorActions.TypedHandlerDelegate
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile
import io.xmake.lang.lua.editor.typing.LuaTypedHandler
import io.xmake.lang.xmake.language.XMakeLanguage

/** Concrete Xmake registration for the reusable Lua typed handler. */
class XMakeLuaTypedHandler : TypedHandlerDelegate() {

    private val delegate = LuaTypedHandler(XMakeLanguage.INSTANCE)

    override fun beforeCharTyped(
        c: Char,
        project: Project,
        editor: Editor,
        file: PsiFile,
        fileType: FileType
    ): Result = delegate.beforeCharTyped(c, project, editor, file, fileType)

    override fun charTyped(
        c: Char,
        project: Project,
        editor: Editor,
        file: PsiFile
    ): Result = delegate.charTyped(c, project, editor, file)
}
