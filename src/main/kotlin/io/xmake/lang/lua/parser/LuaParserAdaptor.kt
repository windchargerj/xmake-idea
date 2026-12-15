package io.xmake.lang.lua.parser

import com.intellij.lang.Language
import com.intellij.lang.PsiBuilder
import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.IFileElementType
import io.xmake.lang.lua.dialect.LuaSyntax
import io.xmake.lang.lua.grammar.LuaParser
import org.antlr.intellij.adaptor.lexer.RuleIElementType
import org.antlr.intellij.adaptor.parser.ANTLRParseTreeToPSIConverter
import org.antlr.intellij.adaptor.parser.ANTLRParserAdaptor
import org.antlr.v4.runtime.Parser
import org.antlr.v4.runtime.tree.ParseTree

class LuaParserAdaptor(
    language: Language,
    parser: Parser,
    private val syntax: () -> LuaSyntax
) : ANTLRParserAdaptor(language, parser) {

    override fun parse(parser: Parser, root: IElementType): ParseTree {
        val luaParser = parser as LuaParser

        luaParser.syntax = syntax()
        luaParser.errorHandler = LuaParserErrorStrategy()
        luaParser.interpreter = LuaParserATNSimulator(
            luaParser,
            luaParser.atn,
            luaParser.interpreter.decisionToDFA,
            luaParser.interpreter.sharedContextCache
        )

        return when (root) {
            is IFileElementType -> luaParser.start_()
            is RuleIElementType -> {
                when (root.ruleIndex) {
                    LuaParser.RULE_functiondef -> luaParser.functiondef()
                    else -> luaParser.getInvokingContext(root.ruleIndex)
                }
            }
            else -> luaParser.start_()
        }
    }

    override fun createListener(
        parser: Parser,
        root: IElementType,
        builder: PsiBuilder
    ): ANTLRParseTreeToPSIConverter =
        LuaParseTreeToPSIConverter(language, parser, builder)
}
