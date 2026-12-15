package io.xmake.lang.lua.parser

import com.intellij.lang.Language
import com.intellij.psi.tree.IFileElementType
import com.intellij.psi.tree.TokenSet
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.grammar.LuaParser
import org.antlr.intellij.adaptor.lexer.PSIElementTypeFactory
import org.antlr.v4.runtime.VocabularyImpl

data class LuaParserElementTypes(
    val file: IFileElementType,
    val comments: TokenSet,
    val whitespace: TokenSet,
    val strings: TokenSet
)

/** The keywords the Lua lexer knows, in lexical order, as [LuaLexer] token numbers. */
internal val LUA_KEYWORD_TOKENS = intArrayOf(
    LuaLexer.AND, LuaLexer.BREAK, LuaLexer.DO, LuaLexer.ELSE, LuaLexer.ELSEIF, LuaLexer.END,
    LuaLexer.FALSE, LuaLexer.FOR, LuaLexer.FUNCTION, LuaLexer.GOTO, LuaLexer.IF, LuaLexer.IN,
    LuaLexer.LOCAL, LuaLexer.NIL, LuaLexer.NOT, LuaLexer.OR, LuaLexer.REPEAT, LuaLexer.RETURN,
    LuaLexer.THEN, LuaLexer.TRUE, LuaLexer.UNTIL, LuaLexer.WHILE
)

/** The texts of [LUA_KEYWORD_TOKENS], as code writes them and completion offers them. */
internal fun luaKeywordTexts(): List<String> {
    val symbolicNames = (LuaParser.VOCABULARY as VocabularyImpl).symbolicNames
    return LUA_KEYWORD_TOKENS.map { token -> symbolicNames[token]!!.lowercase() }
}

/** The strings the lexer hands out, short and long bracket, closed and unterminated. */
internal val LUA_STRING_TOKENS = intArrayOf(
    LuaLexer.NORMALSTRING,
    LuaLexer.CHARSTRING,
    LuaLexer.LONGSTRING,
    LuaLexer.UNTERMINATED_NORMALSTRING,
    LuaLexer.UNTERMINATED_CHARSTRING,
    LuaLexer.UNTERMINATED_LONGSTRING
)

/** A [TokenSet] of [LuaLexer] token numbers for [language]. */
internal fun luaTokenSet(language: Language, vararg tokens: Int): TokenSet =
    PSIElementTypeFactory.createTokenSet(language, *tokens)

object LuaElementTypes {
    fun defineFor(language: Language): LuaParserElementTypes {
        PSIElementTypeFactory.defineLanguageIElementTypes(
            language,
            (LuaParser.VOCABULARY as VocabularyImpl).symbolicNames,
            LuaParser.ruleNames
        )
        return LuaParserElementTypes(
            file = IFileElementType(language),
            comments = luaTokenSet(
                language,
                LuaLexer.COMMENT,
                LuaLexer.UNTERMINATED_LONG_COMMENT,
                LuaLexer.SHEBANG
            ),
            whitespace = luaTokenSet(language, LuaLexer.WS),
            strings = luaTokenSet(language, *LUA_STRING_TOKENS)
        )
    }
}
