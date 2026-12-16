package io.xmake.lang.lua.parser

import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.grammar.LuaParser
import org.antlr.v4.runtime.DefaultErrorStrategy
import org.antlr.v4.runtime.Parser
import org.antlr.v4.runtime.RecognitionException
import org.antlr.v4.runtime.Token

class LuaParserErrorStrategy : DefaultErrorStrategy() {

    // Nested argument lists can stop at the same token. Let the enclosing rule resume there.
    private fun atArgumentBoundary(parser: Parser): Boolean {
        val token = parser.currentToken.type
        val inArguments = when (val context = parser.context) {
            is LuaParser.ArgsContext -> context.OP() != null
            is LuaParser.ExpContext ->
                (token == LuaLexer.CP || token in STATEMENT_BOUNDARIES) &&
                    context.childCount == 0 && parser.inputStream.LA(-1) == LuaLexer.COMMA &&
                    context.parent is LuaParser.ExplistContext && context.parent.parent is LuaParser.ArgsContext
            else -> false
        }
        return inArguments && getErrorRecoverySet(parser).contains(token)
    }

    override fun recover(recognizer: Parser, e: RecognitionException) {
        if (!atArgumentBoundary(recognizer)) super.recover(recognizer, e)
    }

    override fun singleTokenDeletion(recognizer: Parser): Token? {
        val input = recognizer.inputStream
        val currentTokenType = input.LA(1)
        val nextTokenType = input.LA(2)

        // The recovery set also includes names and operators. Allow a stray token
        // between an argument and a real ')' to be deleted, as in f(x.).
        val args = recognizer.context as? LuaParser.ArgsContext
        val beforeClose = nextTokenType == LuaLexer.CP && currentTokenType !in STATEMENT_BOUNDARIES &&
            args?.explist() != null
        if (!beforeClose && atArgumentBoundary(recognizer)) return null

        // Preserve callback/block boundaries like `end)` and report the missing delimiter locally.
        if (currentTokenType in BLOCK_BOUNDARY_TOKENS &&
            nextTokenType in CLOSING_DELIMITER_TOKENS &&
            recognizer.expectedTokens.contains(nextTokenType)
        ) {
            return null
        }

        return super.singleTokenDeletion(recognizer)
    }

    companion object {
        private val BLOCK_BOUNDARY_TOKENS = setOf(
            LuaLexer.END,
            LuaLexer.ELSE,
            LuaLexer.ELSEIF,
            LuaLexer.UNTIL
        )

        // Keywords that cannot start a Lua expression.
        private val STATEMENT_BOUNDARIES = BLOCK_BOUNDARY_TOKENS + setOf(
            LuaLexer.LOCAL, LuaLexer.RETURN, LuaLexer.BREAK, LuaLexer.GOTO,
            LuaLexer.DO, LuaLexer.WHILE, LuaLexer.REPEAT, LuaLexer.IF, LuaLexer.FOR,
        )

        private val CLOSING_DELIMITER_TOKENS = setOf(
            LuaLexer.CP,
            LuaLexer.CCU,
            LuaLexer.CB
        )
    }
}
