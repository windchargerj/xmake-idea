package io.xmake.lang.lua.editor.typing

import com.intellij.codeInsight.editorActions.SimpleTokenSetQuoteHandler
import com.intellij.lang.Language
import io.xmake.lang.lua.grammar.LuaLexer
import org.antlr.intellij.adaptor.lexer.PSIElementTypeFactory

class LuaQuoteHandler(language: Language) : SimpleTokenSetQuoteHandler(
    PSIElementTypeFactory.createTokenSet(
        language,
        LuaLexer.NORMALSTRING,
        LuaLexer.CHARSTRING,
        // Line-bounded recovery tokens: typing a quote inside an unterminated
        // string must close it instead of inserting a second quote.
        LuaLexer.UNTERMINATED_NORMALSTRING,
        LuaLexer.UNTERMINATED_CHARSTRING
    )
)
