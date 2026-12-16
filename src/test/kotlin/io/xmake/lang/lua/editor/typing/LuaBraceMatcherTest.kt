package io.xmake.lang.lua.editor.typing

import com.intellij.codeInsight.highlighting.BraceMatchingUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.xmake.language.XMakeLanguage
import org.antlr.intellij.adaptor.lexer.PSIElementTypeFactory

class LuaBraceMatcherTest : XMakeTestCase() {

    fun testExposesLuaBracePairsAndConstructStart() {
        val matcher = LuaBraceMatcher(XMakeLanguage.INSTANCE)
        val tokenTypes = PSIElementTypeFactory.getTokenIElementTypes(XMakeLanguage.INSTANCE)
        val pairs = matcher.pairs

        fun assertPair(open: Int, close: Int, structural: Boolean) {
            val left = tokenTypes[open]
            val pair = pairs.single { it.leftBraceType == left }
            assertEquals(left.toString(), tokenTypes[close], pair.rightBraceType)
            assertEquals(left.toString(), structural, pair.isStructural)
        }

        assertEquals(7, pairs.size)
        assertPair(LuaLexer.OP, LuaLexer.CP, structural = false)
        assertPair(LuaLexer.OB, LuaLexer.CB, structural = false)
        assertPair(LuaLexer.OCU, LuaLexer.CCU, structural = true)
        assertPair(LuaLexer.FUNCTION, LuaLexer.END, structural = true)
        assertPair(LuaLexer.IF, LuaLexer.END, structural = true)
        assertPair(LuaLexer.DO, LuaLexer.END, structural = true)
        assertPair(LuaLexer.REPEAT, LuaLexer.UNTIL, structural = true)

        code { "target(\"demo\")" }.editor {
            assertEquals(4, matcher.getCodeConstructStart(file, 4))
            assertTrue(matcher.isPairedBracesAllowedBeforeType(tokenTypes[LuaLexer.OP], null))
        }
    }

    fun testEditorMatchesNestedDelimitersInBothDirections() {
        val text = "print({items[index]})"
        val file = configureXMakeLua(text)
        val editor = myFixture.editor
        for ((open, close) in listOf('(' to ')', '{' to '}', '[' to ']')) {
            editor.caretModel.moveToOffset(text.indexOf(open))
            assertEquals(text.indexOf(close), BraceMatchingUtil.getMatchedBraceOffset(editor, true, file))
            editor.caretModel.moveToOffset(text.indexOf(close))
            assertEquals(text.indexOf(open), BraceMatchingUtil.getMatchedBraceOffset(editor, false, file))
        }
    }
}
