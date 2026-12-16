package io.xmake.lang.lua.parser

import com.intellij.lang.Language
import com.intellij.lang.PsiBuilder
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.grammar.LuaParser
import io.xmake.lang.lua.grammar.LuaParserBase
import org.antlr.intellij.adaptor.parser.ANTLRParseTreeToPSIConverter
import org.antlr.v4.runtime.Parser
import org.antlr.v4.runtime.ParserRuleContext
import org.antlr.v4.runtime.Token
import org.antlr.v4.runtime.tree.ErrorNode
import org.antlr.v4.runtime.tree.TerminalNode

class LuaParseTreeToPSIConverter(
    language: Language,
    parser: Parser,
    builder: PsiBuilder
) : ANTLRParseTreeToPSIConverter(language, parser, builder) {

    private var lastArgumentErrorIndex = -1

    private fun reportMissing(message: String) {
        // The innermost missing argument or delimiter owns the insertion point.
        val index = builder.rawTokenIndex()
        if (lastArgumentErrorIndex == index) return
        lastArgumentErrorIndex = index
        builder.error(message)
    }

    override fun visitTerminal(node: TerminalNode) {
        if (node.symbol.type != Token.EOF) super.visitTerminal(node)
    }

    // An empty rule ends at the last token consumed before it began.
    private fun ParserRuleContext.isMissingArgument(): Boolean =
        this is LuaParser.ExpContext && childCount == 0 && exception != null && stop?.type == LuaLexer.COMMA &&
            parent is LuaParser.ExplistContext && parent.parent is LuaParser.ArgsContext

    override fun enterEveryRule(ctx: ParserRuleContext) {
        if (ctx.isMissingArgument()) {
            // Mark the gap before the builder skips comments or the next line.
            reportMissing("Expected an argument after ','")
            return
        }
        super.enterEveryRule(ctx)
    }

    override fun visitErrorNode(node: ErrorNode) {
        val args = node.parent as? LuaParser.ArgsContext
        val token = node.symbol
        if (token.type != LuaLexer.COMMA || token.tokenIndex < 0 || args?.getChild(1) !== node) {
            return super.visitErrorNode(node)
        }
        val marker = builder.mark()
        builder.advanceLexer()
        marker.error("Expected an argument before ','")
    }

    override fun exitEveryRule(ctx: ParserRuleContext) {
        if (ctx.isMissingArgument()) return
        // EOF and statement boundaries can leave an open list without an error node.
        // A consumed error token, such as a leading comma, already has a marker.
        if (ctx is LuaParser.ArgsContext && ctx.OP() != null && ctx.CP() == null &&
            ctx.children.none { it is ErrorNode }
        ) {
            reportMissing(LuaParserBase.MISSING_CLOSING_PAREN)
        }
        val marker = markers.pop()
        when (ctx.ruleIndex) {
            LuaParser.RULE_invalidExpressionStatement ->
                marker.error("expected '=' or call arguments")

            else ->
                marker.done(ruleElementTypes[ctx.ruleIndex])
        }
    }
}
