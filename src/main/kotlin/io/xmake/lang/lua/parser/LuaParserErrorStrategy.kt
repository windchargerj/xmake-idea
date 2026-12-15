package io.xmake.lang.lua.parser

import io.xmake.lang.lua.grammar.LuaLexer
import org.antlr.v4.runtime.DefaultErrorStrategy
import org.antlr.v4.runtime.Parser
import org.antlr.v4.runtime.Token

class LuaParserErrorStrategy : DefaultErrorStrategy() {

    override fun singleTokenDeletion(recognizer: Parser): Token? {
        val input = recognizer.inputStream
        val currentTokenType = input.LA(1)
        val nextTokenType = input.LA(2)
        val expectedTokens = recognizer.expectedTokens

        // Preserve callback/block boundaries like `end)` and report the missing delimiter locally.
        if (currentTokenType in BLOCK_BOUNDARY_TOKENS &&
            nextTokenType in CLOSING_DELIMITER_TOKENS &&
            expectedTokens.contains(nextTokenType)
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

        private val CLOSING_DELIMITER_TOKENS = setOf(
            LuaLexer.CP,
            LuaLexer.CCU,
            LuaLexer.CB
        )
    }
}
