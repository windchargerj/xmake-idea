package io.xmake.lang.xmake.ide.completion.context

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.LuaTableConstructor
import io.xmake.lang.lua.text.LuaCommentTextScanner
import io.xmake.lang.lua.text.LuaMemberAccessTextRecovery

internal object CompletionSyntaxContext {

    fun hasMemberAccessSyntax(parameters: CompletionParameters): Boolean =
        // Heuristic boundary: completion dispatch asks the live document before a stable PSI call exists.
        LuaMemberAccessTextRecovery.detectMemberAccessSyntax(
            parameters.editor.document.text,
            parameters.editor.caretModel.offset
        ) != null

    fun isInsideStringLiteral(position: PsiElement): Boolean =
        PsiTreeUtil.getParentOfType(position, LuaString::class.java, false) != null

    fun isInsideTableConstructor(position: PsiElement): Boolean =
        PsiTreeUtil.getParentOfType(position, LuaTableConstructor::class.java, false) != null

    fun allowsIdentifierCompletion(position: PsiElement): Boolean =
        !isInsideTableConstructor(position) || shouldAllowIdentifierCompletionInTable(position)

    fun shouldAllowIdentifierCompletionInTable(position: PsiElement): Boolean {
        val identifier = position as? LuaIdentifier
            ?: PsiTreeUtil.getParentOfType(position, LuaIdentifier::class.java, false)
            ?: return false
        return !LuaIdentifierRoles.isTableKey(identifier)
    }

    fun isInsideComment(
        parameters: CompletionParameters,
        checkCanceled: () -> Unit = ProgressManager::checkCanceled
    ): Boolean {
        val offset = parameters.offset
        val text = parameters.editor.document.text
        if (LuaCommentTextScanner.isInSingleLineComment(text, offset)) {
            return true
        }
        return LuaCommentTextScanner.isInsideBlockComment(text, offset, checkCanceled)
    }
}
