package io.xmake.lang.xmake.ide.formatting

import com.intellij.formatting.Indent
import com.intellij.lang.ASTNode
import com.intellij.psi.PsiElement
import com.intellij.psi.codeStyle.CommonCodeStyleSettings
import io.xmake.lang.lua.editor.formatting.LuaIndentWidth
import io.xmake.lang.lua.editor.formatting.LuaFormattingIndentationPolicy
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.scopes.model.DomainState
import io.xmake.lang.xmake.analysis.scopes.domainState
import io.xmake.lang.xmake.analysis.scopes.domainStateAt
import io.xmake.lang.xmake.analysis.scopes.model.namespaceDepth
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.ide.closesScopeOnItsLine
import io.xmake.lang.xmake.ide.endsScope
import io.xmake.lang.xmake.ide.isStructuralCall
import io.xmake.lang.xmake.ide.opensScope

internal class XMakeLuaBlockIndentation(
    private val commonSettings: CommonCodeStyleSettings
) : LuaFormattingIndentationPolicy {
    override fun rootStatementIndent(statement: LuaStatement): Indent =
        indentOf(rootIndentDepthForStatement(statement))

    override fun rootCommentIndent(comment: PsiElement): Indent =
        indentOf(scopeIndentDepthFor(comment))

    override fun rootInsertionIndent(
        currentBlock: LuaBlock,
        previousMeaningfulChild: ASTNode?,
        opensLuaBlock: (LuaStatement) -> Boolean
    ): Indent =
        indentOf(insertionIndentDepth(currentBlock, previousMeaningfulChild, opensLuaBlock))

    override fun isIndentedStatement(statement: LuaStatement): Boolean {
        if (statement.isStructuralCall()) {
            return false
        }
        return statement.domainState().primaryScope.domain == DomainKind.CONFIGURATION
    }

    override fun opensStructure(statement: LuaStatement): Boolean =
        statement.opensScope()

    private fun insertionIndentDepth(
        currentBlock: LuaBlock,
        previousMeaningfulChild: ASTNode?,
        opensLuaBlock: (LuaStatement) -> Boolean
    ): Int {
        if (previousMeaningfulChild == null) {
            return 0
        }

        val file = currentBlock.containingFile
        val insertionOffset = previousMeaningfulChild.textRange.endOffset
        val previousPsi = previousMeaningfulChild.psi
        if (previousPsi is LuaStatement) {
            return postStatementIndentDepth(previousPsi, opensLuaBlock)
        }

        if (insertionOffset < file.textLength) {
            return scopeIndentDepthFor(file.domainStateAt(insertionOffset))
        }

        return scopeIndentDepthFor(previousPsi)
    }

    private fun rootIndentDepthForStatement(statement: LuaStatement): Int {
        val depth = scopeIndentDepthFor(statement)
        return when {
            opensStructure(statement) || statement.endsScope() -> (depth - 1).coerceAtLeast(0)
            else -> depth
        }
    }

    private fun postStatementIndentDepth(
        statement: LuaStatement,
        opensLuaBlock: (LuaStatement) -> Boolean
    ): Int {
        val depth = scopeIndentDepthFor(statement)
        return when {
            statement.endsScope() -> (depth - 1).coerceAtLeast(0)
            statement.closesScopeOnItsLine() -> (depth - 1).coerceAtLeast(0)
            opensLuaBlock(statement) -> depth + 1
            else -> depth
        }
    }

    private fun indentOf(depth: Int): Indent {
        if (depth <= 0) return Indent.getNoneIndent()
        return Indent.getSpaceIndent(LuaIndentWidth.indentColumns(commonSettings.indentOptions, depth))
    }

    private fun scopeIndentDepthFor(element: PsiElement): Int =
        scopeIndentDepthFor(element.domainState())

    private fun scopeIndentDepthFor(state: DomainState): Int =
        namespaceDepth(state.primaryScope.root) + when (state.primaryScope.domain) {
            DomainKind.CONFIGURATION -> 1
            else -> 0
        }
}
