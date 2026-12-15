package io.xmake.lang.lua.editor.highlighting

import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.colors.CodeInsightColors
import com.intellij.openapi.editor.colors.TextAttributesKey

object LuaTextAttributes {
    val IDENTIFIER: TextAttributesKey = DefaultLanguageHighlighterColors.IDENTIFIER
    val KEYWORD: TextAttributesKey = DefaultLanguageHighlighterColors.KEYWORD
    val STRING: TextAttributesKey = DefaultLanguageHighlighterColors.STRING
    val NUMBER: TextAttributesKey = DefaultLanguageHighlighterColors.NUMBER
    val COMMENT: TextAttributesKey = DefaultLanguageHighlighterColors.LINE_COMMENT
    val OPERATION_SIGN: TextAttributesKey = DefaultLanguageHighlighterColors.OPERATION_SIGN
    val BRACKETS: TextAttributesKey = DefaultLanguageHighlighterColors.BRACKETS
    val PARENTHESES: TextAttributesKey = DefaultLanguageHighlighterColors.PARENTHESES
    val COMMA: TextAttributesKey = DefaultLanguageHighlighterColors.COMMA
    val DOT: TextAttributesKey = DefaultLanguageHighlighterColors.DOT

    /** A token no lexical rule accepts, or one the lexer closed early to keep the rest of the
     *  file editable: an unterminated string or long comment. It uses the platform's red
     *  reference text, the same look Kotlin and Java give an unterminated string. */
    val BAD_TOKEN: TextAttributesKey = TextAttributesKey.createTextAttributesKey(
        "XMAKE_LUA_BAD_TOKEN", CodeInsightColors.WRONG_REFERENCES_ATTRIBUTES
    )
}
