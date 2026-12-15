package io.xmake.lang.lua.editor.formatting

import com.intellij.formatting.Alignment
import com.intellij.formatting.FormattingContext
import com.intellij.formatting.FormattingModel
import com.intellij.formatting.FormattingModelBuilder
import com.intellij.formatting.FormattingModelProvider
import com.intellij.formatting.SpacingBuilder
import com.intellij.formatting.Wrap
import com.intellij.formatting.WrapType
import com.intellij.lang.Language
import com.intellij.psi.codeStyle.CodeStyleSettings
import com.intellij.psi.codeStyle.CommonCodeStyleSettings
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.parser.luaTokenSet

internal class LuaFormattingModelBuilder(
    private val language: Language,
    private val indentationPolicyFactory: (CommonCodeStyleSettings) -> LuaFormattingIndentationPolicy
) : FormattingModelBuilder {
    override fun createModel(formattingContext: FormattingContext): FormattingModel {
        val codeStyleSettings = formattingContext.codeStyleSettings
        val commonSettings = codeStyleSettings.getCommonSettings(language)

        return FormattingModelProvider.createFormattingModelForPsiFile(
            formattingContext.containingFile,
            LuaFormattingBlock(
                node = formattingContext.node,
                wrap = Wrap.createWrap(WrapType.NONE, false),
                alignment = Alignment.createAlignment(),
                context = LuaFormattingBlock.TreeContext.of(
                    language = language,
                    commonSettings = commonSettings,
                    spacingBuilder = createSpacingBuilder(codeStyleSettings, commonSettings),
                    indentationPolicy = indentationPolicyFactory(commonSettings)
                )
            ),
            codeStyleSettings
        )
    }

    private fun createSpacingBuilder(
        settings: CodeStyleSettings,
        commonSettings: CommonCodeStyleSettings
    ): SpacingBuilder {
        val assignmentOperators = luaTokenSet(language, LuaLexer.EQ)
        val multiplicativeOperators = luaTokenSet(language, LuaLexer.STAR, LuaLexer.SLASH, LuaLexer.SS, LuaLexer.PER, LuaLexer.CARET)
        val relationalOperators = luaTokenSet(language, LuaLexer.LT, LuaLexer.GT, LuaLexer.LE, LuaLexer.GE)
        val equalityOperators = luaTokenSet(language, LuaLexer.EE, LuaLexer.SQEQ)
        val logicalOperators = luaTokenSet(language, LuaLexer.AND, LuaLexer.OR)
        val concatOperator = luaTokenSet(language, LuaLexer.DD)
        val bitwiseOperators = luaTokenSet(language, LuaLexer.AMP, LuaLexer.PIPE, LuaLexer.LL, LuaLexer.GG)
        val comma = luaTokenSet(language, LuaLexer.COMMA)
        val openParen = luaTokenSet(language, LuaLexer.OP)
        val closeParen = luaTokenSet(language, LuaLexer.CP)
        val openBracket = luaTokenSet(language, LuaLexer.OB)
        val closeBracket = luaTokenSet(language, LuaLexer.CB)
        val openBrace = luaTokenSet(language, LuaLexer.OCU)
        val closeBrace = luaTokenSet(language, LuaLexer.CCU)

        return SpacingBuilder(settings, language)
            .around(assignmentOperators)
            .spaceIf(commonSettings.SPACE_AROUND_ASSIGNMENT_OPERATORS)
            .around(multiplicativeOperators)
            .spaceIf(commonSettings.SPACE_AROUND_MULTIPLICATIVE_OPERATORS)
            .around(relationalOperators)
            .spaceIf(commonSettings.SPACE_AROUND_RELATIONAL_OPERATORS)
            .around(equalityOperators)
            .spaceIf(commonSettings.SPACE_AROUND_EQUALITY_OPERATORS)
            .around(logicalOperators)
            .spaceIf(commonSettings.SPACE_AROUND_LOGICAL_OPERATORS)
            .around(concatOperator)
            .spaceIf(commonSettings.SPACE_AROUND_ADDITIVE_OPERATORS)
            .around(bitwiseOperators)
            .spaceIf(commonSettings.SPACE_AROUND_BITWISE_OPERATORS)
            .after(comma)
            .spaceIf(commonSettings.SPACE_AFTER_COMMA)
            .before(comma)
            .spaceIf(commonSettings.SPACE_BEFORE_COMMA)
            .after(openParen)
            .spaceIf(commonSettings.SPACE_WITHIN_PARENTHESES)
            .before(closeParen)
            .spaceIf(commonSettings.SPACE_WITHIN_PARENTHESES)
            .after(openBracket)
            .spaceIf(commonSettings.SPACE_WITHIN_BRACKETS)
            .before(closeBracket)
            .spaceIf(commonSettings.SPACE_WITHIN_BRACKETS)
            .after(openBrace)
            .spaceIf(commonSettings.SPACE_WITHIN_BRACES)
            .before(closeBrace)
            .spaceIf(commonSettings.SPACE_WITHIN_BRACES)
    }
}
