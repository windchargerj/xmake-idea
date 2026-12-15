package io.xmake.lang.lua.parser

import com.intellij.lang.ASTNode
import com.intellij.lang.Language
import com.intellij.lang.ParserDefinition
import com.intellij.lang.PsiParser
import com.intellij.lexer.Lexer
import com.intellij.openapi.project.Project
import com.intellij.psi.FileViewProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.tree.IFileElementType
import com.intellij.psi.tree.TokenSet
import io.xmake.lang.lua.dialect.LuaDialect
import io.xmake.lang.lua.dialect.LuaSyntax
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.grammar.LuaParser
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaAttributeNameList
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaFieldList
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaFunctionDefinition
import io.xmake.lang.lua.psi.LuaFunctionName
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaParameterList
import io.xmake.lang.lua.psi.LuaReturnStatement
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.LuaTableConstructor
import io.xmake.lang.lua.psi.LuaVarargParameter
import io.xmake.lang.lua.psi.LuaVariableDefinition
import io.xmake.lang.lua.psi.LuaVariableList
import org.antlr.intellij.adaptor.lexer.ANTLRLexerAdaptor
import org.antlr.intellij.adaptor.lexer.RuleIElementType
import org.antlr.intellij.adaptor.lexer.TokenIElementType
import org.antlr.intellij.adaptor.psi.ANTLRPsiNode

/** [syntaxOf] says what the engine that runs a project's files compiles; a definition that names
 *  none has its files parsed as the newest Lua it knows. */
open class LuaParserDefinition(
    private val language: Language,
    private val elementTypes: LuaParserElementTypes,
    private val fileFactory: (FileViewProvider) -> PsiFile,
    private val syntaxOf: (Project) -> LuaSyntax = { LuaDialect.LUA_5_5.syntax },
) : ParserDefinition {

    override fun createLexer(project: Project): Lexer =
        ANTLRLexerAdaptor(language, LuaLexer(null))

    override fun createParser(project: Project): PsiParser =
        LuaParserAdaptor(language, LuaParser(null)) { syntaxOf(project) }

    override fun getWhitespaceTokens(): TokenSet = elementTypes.whitespace

    override fun getCommentTokens(): TokenSet = elementTypes.comments

    override fun getStringLiteralElements(): TokenSet = elementTypes.strings

    override fun spaceExistenceTypeBetweenTokens(left: ASTNode?, right: ASTNode?): ParserDefinition.SpaceRequirements =
        ParserDefinition.SpaceRequirements.MAY

    override fun getFileNodeType(): IFileElementType = elementTypes.file

    override fun createFile(viewProvider: FileViewProvider): PsiFile = fileFactory(viewProvider)

    override fun createElement(node: ASTNode): PsiElement {
        val elementType = node.elementType
        when {
            elementType is TokenIElementType && elementType.antlrTokenType == LuaLexer.NAME ->
                return LuaIdentifier(elementType, node.text)

            elementType is TokenIElementType -> return ANTLRPsiNode(node)
            elementType !is RuleIElementType -> return ANTLRPsiNode(node)
        }

        return when (elementType.ruleIndex) {
            LuaParser.RULE_chunk -> LuaChunk(node)
            LuaParser.RULE_block -> LuaBlock(node)
            LuaParser.RULE_stat -> LuaStatement(node)
            LuaParser.RULE_attnamelist -> LuaAttributeNameList(node)
            LuaParser.RULE_tableconstructor -> LuaTableConstructor(node)
            LuaParser.RULE_varlist -> LuaVariableList(node)
            LuaParser.RULE_var -> LuaVariableDefinition(node)
            LuaParser.RULE_functiondef -> LuaFunctionDefinition(node)
            LuaParser.RULE_funcname -> LuaFunctionName(node)
            LuaParser.RULE_parlist -> LuaParameterList(node)
            LuaParser.RULE_varargparam -> LuaVarargParameter(node)
            LuaParser.RULE_funcbody -> LuaFunctionBody(node)
            LuaParser.RULE_retstat -> LuaReturnStatement(node)
            LuaParser.RULE_functioncall -> LuaFunctionCall(node)
            LuaParser.RULE_args -> LuaArgs(node)
            LuaParser.RULE_string -> LuaString(node)
            LuaParser.RULE_explist -> LuaExpressionList(node)
            LuaParser.RULE_exp -> LuaExpression(node)
            LuaParser.RULE_fieldlist -> LuaFieldList(node)
            else -> ANTLRPsiNode(node)
        }
    }
}
