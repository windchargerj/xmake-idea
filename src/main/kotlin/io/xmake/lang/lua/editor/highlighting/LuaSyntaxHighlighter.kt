package io.xmake.lang.lua.editor.highlighting

import com.intellij.lang.Language
import com.intellij.lexer.Lexer
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.grammar.LuaLexer.*
import io.xmake.lang.lua.parser.LUA_KEYWORD_TOKENS
import org.antlr.intellij.adaptor.lexer.ANTLRLexerAdaptor
import org.antlr.intellij.adaptor.lexer.TokenIElementType

class LuaSyntaxHighlighter(private val language: Language) : SyntaxHighlighter {

    override fun getHighlightingLexer(): Lexer = ANTLRLexerAdaptor(language, LuaLexer(null))

    // CLion 2026.3 tightened the platform signature to a non-null element type.
    override fun getTokenHighlights(tokenType: IElementType): Array<TextAttributesKey> {
        if (tokenType == TokenType.BAD_CHARACTER || tokenType.isUnexpectedChar()) {
            return BAD_TOKEN_KEYS
        }

        return when ((tokenType as? TokenIElementType)?.antlrTokenType) {
            UNTERMINATED_NORMALSTRING, UNTERMINATED_CHARSTRING,
            UNTERMINATED_LONGSTRING, UNTERMINATED_LONG_COMMENT -> BAD_TOKEN_KEYS
            in LUA_KEYWORD -> KEYWORD_KEYS
            in LUA_STRING -> STRING_KEYS
            in LUA_NUMBER -> NUMBER_KEYS
            COMMENT -> COMMENT_KEYS
            NAME -> IDENTIFIER_KEYS
            in LUA_OPERATORS -> OPERATION_SIGN_KEYS
            in LUA_BRACKETS -> BRACKETS_KEYS
            in LUA_PARENTHESES -> PARENTHESES_KEYS
            in LUA_SEPARATORS -> COMMA_KEYS
            DOT -> DOT_KEYS
            // Shebang
            SHEBANG -> COMMENT_KEYS
            else -> EMPTY_KEYS
        }
    }

    companion object {
        private val EMPTY_KEYS = emptyArray<TextAttributesKey>()
        private val BAD_TOKEN_KEYS = arrayOf(LuaTextAttributes.BAD_TOKEN)
        private val KEYWORD_KEYS = arrayOf(LuaTextAttributes.KEYWORD)
        private val STRING_KEYS = arrayOf(LuaTextAttributes.STRING)
        private val NUMBER_KEYS = arrayOf(LuaTextAttributes.NUMBER)
        private val COMMENT_KEYS = arrayOf(LuaTextAttributes.COMMENT)
        private val IDENTIFIER_KEYS = arrayOf(LuaTextAttributes.IDENTIFIER)
        private val OPERATION_SIGN_KEYS = arrayOf(LuaTextAttributes.OPERATION_SIGN)
        private val BRACKETS_KEYS = arrayOf(LuaTextAttributes.BRACKETS)
        private val PARENTHESES_KEYS = arrayOf(LuaTextAttributes.PARENTHESES)
        private val COMMA_KEYS = arrayOf(LuaTextAttributes.COMMA)
        private val DOT_KEYS = arrayOf(LuaTextAttributes.DOT)

        private val LUA_KEYWORD = LUA_KEYWORD_TOKENS.toHashSet()
        private val LUA_STRING = arrayOf(NORMALSTRING, CHARSTRING, LONGSTRING)
        private val LUA_NUMBER = arrayOf(INT, HEX, FLOAT, HEX_FLOAT)
        private val LUA_OPERATORS = arrayOf(
            EQ, PLUS, MINUS, STAR, SLASH, PER, CARET,
            EE, SQEQ, LE, GE, LT, GT,
            AMP, PIPE, SS, LL, GG,
            NOT, AND, OR,
            DDD, DD, COL, SQUIG, CC, POUND
        )
        private val LUA_BRACKETS = arrayOf(OCU, CCU, OB, CB)
        private val LUA_PARENTHESES = arrayOf(OP, CP)
        private val LUA_SEPARATORS = arrayOf(COMMA, SEMI)
    }
}

private fun IElementType?.isUnexpectedChar(): Boolean =
    (this as? TokenIElementType)?.antlrTokenType == UNEXPECTED_CHAR
