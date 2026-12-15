package io.xmake.lang.lua.editor.formatting

import com.intellij.formatting.Spacing
import com.intellij.lang.ASTNode
import com.intellij.lang.Language
import com.intellij.psi.codeStyle.CommonCodeStyleSettings
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.parser.luaTokenSet
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionBody

internal class LuaBlockSpacing(
    private val language: Language,
    private val commonSettings: CommonCodeStyleSettings,
    private val nodeTraversal: LuaFormattingNodeTraversal = LuaFormattingNodeTraversal(language)
) {
    companion object {
        private val UNARY_OPERATOR_PREFIXES = setOf(
            "(",
            "{",
            "[",
            ",",
            "=",
            "+",
            "-",
            "*",
            "/",
            "%",
            "^",
            "..",
            "~",
            "&",
            "|",
            "<<",
            ">>",
            "and",
            "or",
            "not",
            "return"
        )
    }

    private val contextualAdditiveOperators = luaTokenSet(language, LuaLexer.PLUS, LuaLexer.MINUS)
    private val contextualBitwiseOperator = luaTokenSet(language, LuaLexer.SQUIG)
    fun customSpacing(leftNode: ASTNode?, rightNode: ASTNode): Spacing? {
        spacingAroundContextualOperator(leftNode, rightNode)?.let { return it }
        spacingBeforeDelimitedBody(leftNode, rightNode)?.let { return it }

        return null
    }

    private fun spacingAroundContextualOperator(leftNode: ASTNode?, rightNode: ASTNode): Spacing? {
        val operatorNode = when {
            leftNode != null && isContextualOperator(leftNode) -> leftNode
            isContextualOperator(rightNode) -> rightNode
            else -> return null
        }

        val spaces = when {
            contextualAdditiveOperators.contains(operatorNode.elementType) -> {
                if (operatorNode.isUnaryOperator()) 0 else spaces(commonSettings.SPACE_AROUND_ADDITIVE_OPERATORS)
            }

            contextualBitwiseOperator.contains(operatorNode.elementType) -> {
                if (operatorNode.isUnaryOperator()) 0 else spaces(commonSettings.SPACE_AROUND_BITWISE_OPERATORS)
            }

            else -> return null
        }

        return fixedSpacing(spaces)
    }

    private fun spacingBeforeDelimitedBody(leftNode: ASTNode?, rightNode: ASTNode): Spacing? {
        if (leftNode == null) {
            return null
        }

        val spaces = when (rightNode.psi) {
            is LuaArgs -> spaces(commonSettings.SPACE_BEFORE_METHOD_CALL_PARENTHESES)
            is LuaFunctionBody -> spaces(commonSettings.SPACE_BEFORE_METHOD_PARENTHESES)
            else -> return null
        }

        return fixedSpacing(spaces)
    }

    private fun isContextualOperator(node: ASTNode): Boolean =
        contextualAdditiveOperators.contains(node.elementType) || contextualBitwiseOperator.contains(node.elementType)

    private fun ASTNode.isUnaryOperator(): Boolean {
        val previousSibling = previousSignificantSibling()
        return previousSibling?.text in UNARY_OPERATOR_PREFIXES || previousSibling == null
    }

    private fun ASTNode.previousSignificantSibling(): ASTNode? =
        generateSequence(treePrev) { it.treePrev }
            .firstOrNull(nodeTraversal::isMeaningfulNode)

    private fun spaces(enabled: Boolean): Int = if (enabled) 1 else 0

    private fun fixedSpacing(spaces: Int): Spacing =
        Spacing.createSpacing(spaces, spaces, 0, commonSettings.KEEP_LINE_BREAKS, commonSettings.KEEP_BLANK_LINES_IN_CODE)
}
