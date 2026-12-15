package io.xmake.lang.lua.editor.typing

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.xmake.language.XMakeLanguage
import org.antlr.intellij.adaptor.lexer.PSIElementTypeFactory

class LuaBraceMatcherTest : XMakeTestCase() {

    fun testExposesLuaBracePairsAndConstructStart() {
        val matcher = LuaBraceMatcher(XMakeLanguage.INSTANCE)
        val tokenTypes = PSIElementTypeFactory.getTokenIElementTypes(XMakeLanguage.INSTANCE)
        val pairs = matcher.pairs

        assertEquals(7, pairs.size)
        assertEquals(tokenTypes[LuaLexer.OP], pairs[0].leftBraceType)
        assertEquals(tokenTypes[LuaLexer.CP], pairs[0].rightBraceType)
        assertEquals(tokenTypes[LuaLexer.OB], pairs[1].leftBraceType)
        assertEquals(tokenTypes[LuaLexer.CB], pairs[1].rightBraceType)
        assertEquals(tokenTypes[LuaLexer.OCU], pairs[2].leftBraceType)
        assertEquals(tokenTypes[LuaLexer.CCU], pairs[2].rightBraceType)
        assertEquals(tokenTypes[LuaLexer.FUNCTION], pairs[3].leftBraceType)
        assertEquals(tokenTypes[LuaLexer.IF], pairs[4].leftBraceType)
        assertEquals(tokenTypes[LuaLexer.DO], pairs[5].leftBraceType)
        assertEquals(tokenTypes[LuaLexer.REPEAT], pairs[6].leftBraceType)
        assertEquals(tokenTypes[LuaLexer.END], pairs[3].rightBraceType)
        assertEquals(tokenTypes[LuaLexer.END], pairs[4].rightBraceType)
        assertEquals(tokenTypes[LuaLexer.END], pairs[5].rightBraceType)
        assertEquals(tokenTypes[LuaLexer.UNTIL], pairs[6].rightBraceType)
        assertFalse(pairs[0].isStructural)
        assertFalse(pairs[1].isStructural)
        assertTrue(pairs[2].isStructural)
        assertTrue(pairs[3].isStructural)
        assertTrue(pairs[4].isStructural)
        assertTrue(pairs[5].isStructural)
        assertTrue(pairs[6].isStructural)

        code { "target(\"demo\")" }.editor {
            assertEquals(4, matcher.getCodeConstructStart(file, 4))
            assertTrue(matcher.isPairedBracesAllowedBeforeType(pairs[0].leftBraceType, null))
        }
    }
}
