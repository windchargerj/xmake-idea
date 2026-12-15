package io.xmake.lang.lua.editor.formatting

import com.intellij.formatting.Alignment
import com.intellij.formatting.Block
import com.intellij.formatting.ChildAttributes
import com.intellij.formatting.Indent
import com.intellij.formatting.Spacing
import com.intellij.formatting.SpacingBuilder
import com.intellij.formatting.Wrap
import com.intellij.formatting.WrapType
import com.intellij.lang.ASTNode
import com.intellij.lang.Language
import com.intellij.psi.PsiElement
import com.intellij.psi.codeStyle.CommonCodeStyleSettings
import com.intellij.psi.formatter.common.AbstractBlock
import com.intellij.psi.tree.TokenSet
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.parser.luaTokenSet
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaFieldList
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaTableConstructor

internal class LuaFormattingBlock internal constructor(
    node: ASTNode,
    wrap: Wrap?,
    alignment: Alignment?,
    private val context: TreeContext
) : AbstractBlock(node, wrap, alignment) {

    /** How the tree formats: the spacing rules and the language's block tokens, read once
     *  for the file and shared by every block of it. */
    internal class TreeContext private constructor(
        val spacingBuilder: SpacingBuilder,
        val spacingRules: LuaBlockSpacing,
        val nodeTraversal: LuaFormattingNodeTraversal,
        val indentationPolicy: LuaFormattingIndentationPolicy,
        val blockOpeningTokens: TokenSet,
        val functionHeaderEndTokens: TokenSet,
        val blockClosingTokens: TokenSet
    ) {
        internal companion object {
            fun of(
                language: Language,
                commonSettings: CommonCodeStyleSettings,
                spacingBuilder: SpacingBuilder,
                indentationPolicy: LuaFormattingIndentationPolicy
            ): TreeContext {
                val nodeTraversal = LuaFormattingNodeTraversal(language)
                return TreeContext(
                    spacingBuilder = spacingBuilder,
                    spacingRules = LuaBlockSpacing(language, commonSettings, nodeTraversal),
                    nodeTraversal = nodeTraversal,
                    indentationPolicy = indentationPolicy,
                    blockOpeningTokens = luaTokenSet(language, LuaLexer.DO, LuaLexer.THEN, LuaLexer.ELSE, LuaLexer.REPEAT),
                    functionHeaderEndTokens = luaTokenSet(language, LuaLexer.CP),
                    blockClosingTokens = luaTokenSet(language, LuaLexer.END, LuaLexer.UNTIL)
                )
            }
        }
    }

    internal companion object {
        private val NO_WRAP = Wrap.createWrap(WrapType.NONE, false)
    }

    val luaNode: ASTNode
        get() = myNode

    override fun buildChildren(): List<Block> =
        formattingChildren()
            .map(::createChildBlock)
            .toList()

    private fun createChildBlock(child: ASTNode): Block =
        LuaFormattingBlock(child, NO_WRAP, null, context)

    override fun getIndent(): Indent {
        val parent = myNode.treeParent ?: return Indent.getNoneIndent()
        val parentPsi = parent.psi

        return when (val currentPsi = node.psi) {
            is LuaBlock if parentPsi is LuaFunctionBody -> Indent.getNormalIndent()
            is LuaFieldList if parentPsi is LuaTableConstructor -> Indent.getNormalIndent()
            is LuaBlock if parentPsi is LuaStatement -> Indent.getNormalIndent()
            is LuaBlock if parentPsi is LuaChunk -> Indent.getNoneIndent()
            is LuaStatement -> statementIndent(currentPsi)
            else -> when {
                context.nodeTraversal.isCommentNode(myNode) -> commentIndent(currentPsi)
                else -> Indent.getNoneIndent()
            }
        }
    }

    override fun getSpacing(child1: Block?, child2: Block): Spacing? =
        customSpacing(child1, child2) ?: context.spacingBuilder.getSpacing(this, child1, child2)

    override fun isLeaf(): Boolean =
        myNode.firstChildNode == null

    override fun getChildAttributes(newChildIndex: Int): ChildAttributes =
        when (val currentPsi = node.psi) {
            is LuaStatement -> statementChildAttributes(currentPsi, newChildIndex)
            is LuaFunctionBody,
            is LuaTableConstructor -> ChildAttributes(enforcedNormalIndent(), null)
            is LuaBlock -> blockChildAttributes(currentPsi, newChildIndex)
            else -> ChildAttributes(Indent.getNoneIndent(), null)
        }

    override fun isIncomplete(): Boolean =
        when (val currentPsi = node.psi) {
            is LuaFunctionBody -> !myNode.hasMeaningfulToken(context.blockClosingTokens)
            is LuaStatement -> opensLuaBlock(currentPsi) && !myNode.hasMeaningfulToken(context.blockClosingTokens)
            else -> false
        }

    private fun blockChildAttributes(currentBlock: LuaBlock, newChildIndex: Int): ChildAttributes =
        when {
            currentBlock.parent is LuaChunk -> rootBlockChildAttributes(currentBlock, newChildIndex)
            else -> ChildAttributes(Indent.getNormalIndent(), null)
        }

    private fun rootBlockChildAttributes(currentBlock: LuaBlock, newChildIndex: Int): ChildAttributes {
        val previousMeaningfulChild = formattingChildren()
            .take(newChildIndex)
            .lastOrNull(context.nodeTraversal::isMeaningfulNode)

        return ChildAttributes(
            context.indentationPolicy.rootInsertionIndent(currentBlock, previousMeaningfulChild, ::opensLuaBlock),
            null
        )
    }

    private fun statementChildAttributes(statement: LuaStatement, newChildIndex: Int): ChildAttributes {
        val previousMeaningfulChild = formattingChildren()
            .take(newChildIndex)
            .lastOrNull(context.nodeTraversal::isMeaningfulNode)

        return when {
            previousMeaningfulChild?.isLuaBlockOpeningBoundary() == true ->
                ChildAttributes(enforcedNormalIndent(), null)
            opensLuaBlock(statement) || context.indentationPolicy.opensStructure(statement) ->
                ChildAttributes(enforcedNormalIndent(), null)
            else -> ChildAttributes(Indent.getNoneIndent(), null)
        }
    }

    private fun statementIndent(statement: LuaStatement): Indent {
        val owner = statement.containingLuaBlockOwner()
        return when {
            owner is LuaChunk -> context.indentationPolicy.rootStatementIndent(statement)
            owner is LuaFunctionBody || owner is LuaStatement -> Indent.getNormalIndent()
            context.indentationPolicy.isIndentedStatement(statement) -> Indent.getNormalIndent()
            else -> Indent.getNoneIndent()
        }
    }

    private fun commentIndent(comment: PsiElement): Indent {
        val owner = comment.containingLuaBlockOwner()
        return when {
            owner is LuaChunk -> context.indentationPolicy.rootCommentIndent(comment)
            owner is LuaFunctionBody || owner is LuaStatement -> Indent.getNormalIndent()
            else -> Indent.getNoneIndent()
        }
    }

    private fun formattingChildren(): List<ASTNode> =
        context.nodeTraversal.childrenOf(myNode)

    private fun opensLuaBlock(statement: LuaStatement): Boolean {
        if (statement.node.hasMeaningfulToken(context.blockOpeningTokens) &&
            !statement.node.hasMeaningfulToken(context.blockClosingTokens)
        ) {
            return true
        }

        val lastLeaf = statement.node.lastMeaningfulLeaf() ?: return false
        if (context.blockOpeningTokens.contains(lastLeaf.elementType)) {
            return true
        }
        return context.functionHeaderEndTokens.contains(lastLeaf.elementType) &&
            statement.children.any { it is LuaFunctionBody }
    }

    private fun enforcedNormalIndent(): Indent =
        Indent.getIndent(Indent.Type.NORMAL, false, true)

    private fun PsiElement.containingLuaBlockOwner(): PsiElement? {
        val block = parent as? LuaBlock ?: return null
        return block.parent
    }

    private fun ASTNode.isLuaBlockOpeningBoundary(): Boolean =
        context.blockOpeningTokens.contains(elementType) ||
            (context.functionHeaderEndTokens.contains(elementType) && treeParent?.psi is LuaFunctionBody)

    private fun ASTNode.lastMeaningfulLeaf(): ASTNode? {
        var child = lastChildNode
        while (child != null) {
            child.lastMeaningfulLeaf()?.let { return it }
            child = child.treePrev
        }
        return takeIf(context.nodeTraversal::isMeaningfulNode)
    }

    private fun ASTNode.hasMeaningfulToken(tokens: TokenSet): Boolean {
        var child = firstChildNode
        while (child != null) {
            if (child.hasMeaningfulToken(tokens)) {
                return true
            }
            child = child.treeNext
        }
        return context.nodeTraversal.isMeaningfulNode(this) && tokens.contains(elementType)
    }

    private fun customSpacing(child1: Block?, child2: Block): Spacing? {
        val leftNode = (child1 as? LuaFormattingBlock)?.luaNode
        val rightNode = (child2 as? LuaFormattingBlock)?.luaNode ?: return null
        return context.spacingRules.customSpacing(leftNode, rightNode)
    }
}
