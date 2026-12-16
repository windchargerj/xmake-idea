package io.xmake.lang.xmake.ide.completion.context

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.LuaTableConstructor
import io.xmake.lang.lua.text.LuaCommentTextScanner
import io.xmake.lang.lua.text.LuaStringTextScanner
import io.xmake.lang.xmake.ide.completion.site.CompletionSite

internal object CompletionSyntaxContext {

    fun isInsideStringLiteral(position: PsiElement): Boolean =
        PsiTreeUtil.getParentOfType(position, LuaString::class.java, false) != null

    private fun isInsideTableConstructor(position: PsiElement): Boolean =
        PsiTreeUtil.getParentOfType(position, LuaTableConstructor::class.java, false) != null

    fun allowsIdentifierCompletion(position: PsiElement): Boolean =
        !isInsideTableConstructor(position) || shouldAllowIdentifierCompletionInTable(position)

    private fun shouldAllowIdentifierCompletionInTable(position: PsiElement): Boolean {
        val identifier = position as? LuaIdentifier
            ?: PsiTreeUtil.getParentOfType(position, LuaIdentifier::class.java, false)
            ?: return false
        return !LuaIdentifierRoles.isTableKey(identifier)
    }

    fun isInsideComment(site: CompletionSite): Boolean {
        val text = site.editor.document.text
        return LuaCommentTextScanner.isInSingleLineComment(text, site.offset) ||
            LuaCommentTextScanner.isInsideBlockComment(text, site.offset, ProgressManager::checkCanceled)
    }

    // During indexing, recover unfinished strings directly from the document without resolving calls.
    fun isInsideStringDuringIndexing(site: CompletionSite): Boolean {
        if (isInsideStringLiteral(site.position)) return true
        val document = site.editor.document
        val caret = site.editor.caretModel.offset
        if (LuaStringTextScanner.isInsideLongBracketString(document.text, caret, ProgressManager::checkCanceled)) return true

        val offset = caret.coerceIn(0, document.textLength)
        val lineStart = document.getLineStartOffset(document.getLineNumber(offset))
        return LuaStringTextScanner.isInsideUnclosedShortStringOnCurrentLine(
            document.charsSequence, lineStart, offset, ProgressManager::checkCanceled,
        )
    }
}
