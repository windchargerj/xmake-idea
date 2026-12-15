package io.xmake.lang.xmake.ide.typing

import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegate
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.actionSystem.EditorActionHandler
import com.intellij.openapi.util.Ref
import com.intellij.psi.PsiFile
import io.xmake.lang.lua.editor.typing.LuaEnterBetweenBlockDelimitersHandler
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.ide.leavesScopeOpen
import io.xmake.lang.xmake.language.XMakeLanguage

/** The Lua rules of Enter for xmake.lua, and one of its own: `target("x")` and `option("x")`
 *  open a scope the Lua grammar does not see, so a line after one that is still open belongs to
 *  its body. */
class XMakeLuaEnterBetweenBlockDelimitersHandler : EnterHandlerDelegate {

    private val delegate = LuaEnterBetweenBlockDelimitersHandler(XMakeLanguage.INSTANCE, LuaStatement::leavesScopeOpen)

    override fun preprocessEnter(
        file: PsiFile,
        editor: Editor,
        caretOffset: Ref<Int>,
        caretAdvance: Ref<Int>,
        dataContext: DataContext,
        originalHandler: EditorActionHandler?
    ): EnterHandlerDelegate.Result = delegate.preprocessEnter(
        file,
        editor,
        caretOffset,
        caretAdvance,
        dataContext,
        originalHandler
    )
}
