package io.xmake.lang.lua.parser

import com.intellij.lang.Language
import com.intellij.lang.PsiBuilder
import io.xmake.lang.lua.grammar.LuaParser
import org.antlr.intellij.adaptor.parser.ANTLRParseTreeToPSIConverter
import org.antlr.v4.runtime.Parser
import org.antlr.v4.runtime.ParserRuleContext

class LuaParseTreeToPSIConverter(
    language: Language,
    parser: Parser,
    builder: PsiBuilder
) : ANTLRParseTreeToPSIConverter(language, parser, builder) {

    override fun exitEveryRule(ctx: ParserRuleContext) {
        val marker = markers.pop()
        when (ctx.ruleIndex) {
            LuaParser.RULE_invalidExpressionStatement ->
                marker.error("expected '=' or call arguments")

            else ->
                marker.done(ruleElementTypes[ctx.ruleIndex])
        }
    }
}
