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

    private fun Parser.hasStrayTokenBeforeClose(): Boolean =
        inputStream.LA(2) == LuaLexer.CP && currentToken.type != LuaLexer.CP &&
            currentToken.type !in BLOCK_BOUNDARY_TOKENS

    override fun recover(recognizer: Parser, e: RecognitionException) {
        if (!atArgumentBoundary(recognizer)) return super.recover(recognizer, e)

        // After a comma the expression has already failed. Consume its bad token
        // in recovery mode and leave the real ')' for the argument list.
        if (recognizer.context is LuaParser.ExpContext && recognizer.hasStrayTokenBeforeClose()) {
            recognizer.consume()
        }
    }

    override fun singleTokenDeletion(recognizer: Parser): Token? {
        val input = recognizer.inputStream
        val currentTokenType = input.LA(1)
        val nextTokenType = input.LA(2)

        // After a complete argument ANTLR can delete the stray token itself.
        val args = recognizer.context as? LuaParser.ArgsContext
        val canDelete = args?.explist() != null && recognizer.hasStrayTokenBeforeClose()
        if (!canDelete && atArgumentBoundary(recognizer)) return null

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
