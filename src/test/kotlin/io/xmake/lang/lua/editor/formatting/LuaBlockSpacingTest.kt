package io.xmake.lang.lua.editor.formatting

import com.intellij.application.options.CodeStyle
import com.intellij.lang.ASTNode
import com.intellij.psi.tree.TokenSet
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.xmake.language.XMakeLanguage
import org.antlr.intellij.adaptor.lexer.PSIElementTypeFactory

class LuaBlockSpacingTest : XMakeTestCase() {

    fun testInjectedLanguagePreservesUnaryAndBinaryOperatorIdentity() {
        code {
            """
            local value = left + -right
            local unary = ~mask
            local binary = left ~ right
            """
        }.editor {
            val settings = CodeStyle.getSettings(file).getCommonSettings(file.language)
            val oldAdditive = settings.SPACE_AROUND_ADDITIVE_OPERATORS
            val oldBitwise = settings.SPACE_AROUND_BITWISE_OPERATORS
            try {
                settings.SPACE_AROUND_ADDITIVE_OPERATORS = true
                settings.SPACE_AROUND_BITWISE_OPERATORS = true
                val spacing = LuaBlockSpacing(XMakeLanguage.INSTANCE, settings)
                val nodes = descendants(file.node)
                val plus = nodes.singleToken(LuaLexer.PLUS)
                val minus = nodes.singleToken(LuaLexer.MINUS)
                val squiggles = nodes.tokens(LuaLexer.SQUIG)

                assertNotNull(spacing.customSpacing(plus.treePrev, plus))
                assertNotNull(spacing.customSpacing(minus, minus.treeNext))
                assertNotNull(spacing.customSpacing(squiggles[0], squiggles[0].treeNext))
                assertNotNull(spacing.customSpacing(squiggles[1].treePrev, squiggles[1]))

                settings.SPACE_AROUND_ADDITIVE_OPERATORS = false
                settings.SPACE_AROUND_BITWISE_OPERATORS = false
                val compactSpacing = LuaBlockSpacing(XMakeLanguage.INSTANCE, settings)
                assertNotNull(compactSpacing.customSpacing(plus.treePrev, plus))
                assertNotNull(compactSpacing.customSpacing(squiggles[1].treePrev, squiggles[1]))
            } finally {
                settings.SPACE_AROUND_ADDITIVE_OPERATORS = oldAdditive
                settings.SPACE_AROUND_BITWISE_OPERATORS = oldBitwise
            }
        }
    }

    fun testDelimitedBodiesFollowCommonCodeStyleSettings() {
        code {
            """
            local function build(value)
                print(value)
            end
            """
        }.editor {
            val settings = CodeStyle.getSettings(file).getCommonSettings(file.language)
            val oldCall = settings.SPACE_BEFORE_METHOD_CALL_PARENTHESES
            val oldFunction = settings.SPACE_BEFORE_METHOD_PARENTHESES
            try {
                settings.SPACE_BEFORE_METHOD_CALL_PARENTHESES = true
                settings.SPACE_BEFORE_METHOD_PARENTHESES = true
                val spacing = LuaBlockSpacing(XMakeLanguage.INSTANCE, settings)
                val nodes = descendants(file.node)
                val args = nodes.single { it.psi is LuaArgs }
                val functionBody = nodes.single { it.psi is LuaFunctionBody }

                assertNotNull(spacing.customSpacing(args.treePrev, args))
                assertNotNull(spacing.customSpacing(functionBody.treePrev, functionBody))

                settings.SPACE_BEFORE_METHOD_CALL_PARENTHESES = false
                settings.SPACE_BEFORE_METHOD_PARENTHESES = false
                val compactSpacing = LuaBlockSpacing(XMakeLanguage.INSTANCE, settings)
                assertNotNull(compactSpacing.customSpacing(args.treePrev, args))
                assertNotNull(compactSpacing.customSpacing(functionBody.treePrev, functionBody))
            } finally {
                settings.SPACE_BEFORE_METHOD_CALL_PARENTHESES = oldCall
                settings.SPACE_BEFORE_METHOD_PARENTHESES = oldFunction
            }
        }
    }

    fun testCommonSettingsControlRenderedOperatorAndDelimitedBodySpacing() {
        code {
            """
            local function build(value)
                local compact = left + -right
                local bits = left ~ right
                print(value)
            end
            """
        }.editor {
            val settings = CodeStyle.getSettings(file).getCommonSettings(file.language)
            val oldAdditive = settings.SPACE_AROUND_ADDITIVE_OPERATORS
            val oldBitwise = settings.SPACE_AROUND_BITWISE_OPERATORS
            val oldCall = settings.SPACE_BEFORE_METHOD_CALL_PARENTHESES
            val oldFunction = settings.SPACE_BEFORE_METHOD_PARENTHESES
            try {
                settings.SPACE_AROUND_ADDITIVE_OPERATORS = false
                settings.SPACE_AROUND_BITWISE_OPERATORS = false
                settings.SPACE_BEFORE_METHOD_CALL_PARENTHESES = true
                settings.SPACE_BEFORE_METHOD_PARENTHESES = true

                format().documentIs(
                    """
                    local function build (value)
                        local compact = left+-right
                        local bits = left~right
                        print (value)
                    end
                    """
                )
            } finally {
                settings.SPACE_AROUND_ADDITIVE_OPERATORS = oldAdditive
                settings.SPACE_AROUND_BITWISE_OPERATORS = oldBitwise
                settings.SPACE_BEFORE_METHOD_CALL_PARENTHESES = oldCall
                settings.SPACE_BEFORE_METHOD_PARENTHESES = oldFunction
            }
        }
    }

    fun testUnhandledNodePairHasNoCustomSpacing() {
        code { "local value = source" }.editor {
            val settings = CodeStyle.getSettings(file).getCommonSettings(file.language)
            val spacing = LuaBlockSpacing(XMakeLanguage.INSTANCE, settings)
            val assignment = descendants(file.node).singleToken(LuaLexer.EQ)
            val siblings = LuaFormattingNodeTraversal(XMakeLanguage.INSTANCE).childrenOf(assignment.treeParent)
            val index = siblings.indexOf(assignment)
            val left = siblings[index - 1]
            val right = siblings[index + 1]
            assertEquals("value", left.text)
            assertEquals("source", right.text)
            assertNull(spacing.customSpacing(left, assignment))
            assertNull(spacing.customSpacing(assignment, right))
        }
    }

    private fun List<ASTNode>.singleToken(token: Int): ASTNode = tokens(token).single()

    private fun List<ASTNode>.tokens(token: Int): List<ASTNode> {
        val tokenSet: TokenSet = PSIElementTypeFactory.createTokenSet(XMakeLanguage.INSTANCE, token)
        return filter { tokenSet.contains(it.elementType) }
    }

    private fun descendants(root: ASTNode): List<ASTNode> = buildList {
        fun visit(node: ASTNode) {
            add(node)
            var child = node.firstChildNode
            while (child != null) {
                visit(child)
                child = child.treeNext
            }
        }
        visit(root)
    }
}
