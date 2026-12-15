package io.xmake.lang.lua.editor.formatting

import com.intellij.lang.ASTNode
import com.intellij.lang.Language
import com.intellij.psi.TokenType
import com.intellij.psi.tree.TokenSet
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import org.antlr.intellij.adaptor.lexer.PSIElementTypeFactory

internal class LuaFormattingNodeTraversal(language: Language) {
    private val commentTokens: TokenSet =
        PSIElementTypeFactory.createTokenSet(
            language,
            LuaLexer.COMMENT,
            LuaLexer.UNTERMINATED_LONG_COMMENT,
            LuaLexer.SHEBANG
        )

    fun childrenOf(node: ASTNode): List<ASTNode> =
        generateSequence(node.firstChildNode) { it.treeNext }
            .flatMap(::formattingNodes)
            .toList()

    fun isCommentNode(node: ASTNode): Boolean =
        commentTokens.contains(node.elementType)

    fun isMeaningfulNode(node: ASTNode): Boolean =
        !isWhitespaceNode(node) && !isCommentNode(node) && !isEmptyLuaBlockNode(node)

    private fun formattingNodes(node: ASTNode): Sequence<ASTNode> {
        if (isWhitespaceNode(node)) {
            return emptySequence()
        }

        if (isTransparentLuaBlockNode(node)) {
            return generateSequence(node.firstChildNode) { it.treeNext }
                .flatMap(::formattingNodes)
        }

        return sequenceOf(node)
    }

    private fun isWhitespaceNode(node: ASTNode): Boolean =
        node.elementType == TokenType.WHITE_SPACE

    private fun isEmptyLuaBlockNode(node: ASTNode): Boolean =
        node.psi is LuaBlock &&
            generateSequence(node.firstChildNode) { it.treeNext }
                .none { !isWhitespaceNode(it) && !isCommentNode(it) }

    private fun isTransparentLuaBlockNode(node: ASTNode): Boolean =
        node.psi is LuaBlock && node.treeParent?.psi !is LuaChunk
}
