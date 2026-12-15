package io.xmake.lang.lua.psi

import com.intellij.psi.ContributedReferenceHost
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.grammar.LuaLexer
import org.antlr.v4.runtime.CharStreams
import org.junit.Assert.assertEquals

class LuaStringLiteralTest : XMakeTestCase() {

    fun testParserCreatesQuotedAndCharStringTokenLeaves() {
        val file = configureXMakeLua(
            """
            local quoted = "quoted"
            local char = 'char'
            local long = [[long]]
            local open = [[open
            """.trimIndent()
        )
        val literals = PsiTreeUtil.findChildrenOfType(file, LuaStringLiteral::class.java)

        assertEquals(
            listOf("\"quoted\"", "'char'", "[[long]]", "[[open"),
            literals.map { it.text }
        )
        assertTrue(literals.all { it is ContributedReferenceHost })
    }

    fun testLexerEmitsLevelledLongBracketStringsAsSingleTokens() {
        val lexer = LuaLexer(
            CharStreams.fromString(
                """
                [[plain]]
                [=[level-one]=]
                [==[level-two]==]
                x[1]
                [=not-long]
                """.trimIndent(),
            ),
        )
        val tokens = generateSequence { lexer.nextToken() }
            .takeWhile { it.type != LuaLexer.EOF }
            .filterNot { it.channel == LuaLexer.HIDDEN }
            .toList()

        assertEquals(
            listOf(
                LuaLexer.LONGSTRING to "[[plain]]",
                LuaLexer.LONGSTRING to "[=[level-one]=]",
                LuaLexer.LONGSTRING to "[==[level-two]==]",
                LuaLexer.NAME to "x",
                LuaLexer.OB to "[",
                LuaLexer.INT to "1",
                LuaLexer.CB to "]",
                LuaLexer.OB to "[",
                LuaLexer.EQ to "=",
                LuaLexer.NOT to "not",
                LuaLexer.MINUS to "-",
                LuaLexer.NAME to "long",
                LuaLexer.CB to "]",
            ),
            tokens.map { it.type to it.text },
        )
    }

    /** Lua reads a long bracket to the end of the file when its closer never comes, and refuses
     *  to load the file: such a token is told apart from a finished one. A closer of another
     *  level is content. */
    fun testLexerTellsALongBracketWithoutItsCloserApart() {
        listOf(
            "[[open\nx = 1" to LuaLexer.UNTERMINATED_LONGSTRING,
            "[=[open" to LuaLexer.UNTERMINATED_LONGSTRING,
            "--[[open\nx = 1" to LuaLexer.UNTERMINATED_LONG_COMMENT,
            "--[==[open" to LuaLexer.UNTERMINATED_LONG_COMMENT,
            "[[a]=]b]]" to LuaLexer.LONGSTRING,
            "--[[a]==]b]]" to LuaLexer.COMMENT,
        ).forEach { (source, type) ->
            val lexer = LuaLexer(CharStreams.fromString(source))
            val tokens = generateSequence { lexer.nextToken() }
                .takeWhile { it.type != LuaLexer.EOF }
                .toList()

            assertEquals(source, listOf(type to source), tokens.map { it.type to it.text })
        }
    }
}
