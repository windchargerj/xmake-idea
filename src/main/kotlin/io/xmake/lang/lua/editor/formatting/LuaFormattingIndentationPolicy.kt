package io.xmake.lang.lua.editor.formatting

import com.intellij.formatting.Indent
import com.intellij.lang.ASTNode
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaStatement

internal interface LuaFormattingIndentationPolicy {
    fun rootStatementIndent(statement: LuaStatement): Indent

    fun rootCommentIndent(comment: PsiElement): Indent

    fun rootInsertionIndent(
        currentBlock: LuaBlock,
        previousMeaningfulChild: ASTNode?,
        opensLuaBlock: (LuaStatement) -> Boolean
    ): Indent

    fun isIndentedStatement(statement: LuaStatement): Boolean

    fun opensStructure(statement: LuaStatement): Boolean
}
