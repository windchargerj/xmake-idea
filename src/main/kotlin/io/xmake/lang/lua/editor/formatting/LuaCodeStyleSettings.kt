package io.xmake.lang.lua.editor.formatting

import com.intellij.application.options.IndentOptionsEditor
import com.intellij.application.options.SmartIndentOptionsEditor
import com.intellij.psi.codeStyle.CodeStyleSettingsCustomizable
import com.intellij.psi.codeStyle.CommonCodeStyleSettings
import com.intellij.psi.codeStyle.LanguageCodeStyleSettingsProvider.SettingsType

internal object LuaCodeStyleSettings {

    fun customizeDefaults(
        commonSettings: CommonCodeStyleSettings,
        indentOptions: CommonCodeStyleSettings.IndentOptions
    ) {
        indentOptions.INDENT_SIZE = 4
        indentOptions.TAB_SIZE = 4
        indentOptions.CONTINUATION_INDENT_SIZE = 4
        indentOptions.KEEP_INDENTS_ON_EMPTY_LINES = false
        indentOptions.USE_TAB_CHARACTER = false

        commonSettings.SPACE_AROUND_ASSIGNMENT_OPERATORS = true
        commonSettings.SPACE_AROUND_LOGICAL_OPERATORS = true
        commonSettings.SPACE_AROUND_EQUALITY_OPERATORS = true
        commonSettings.SPACE_AROUND_RELATIONAL_OPERATORS = true
        commonSettings.SPACE_AROUND_ADDITIVE_OPERATORS = true
        commonSettings.SPACE_AROUND_MULTIPLICATIVE_OPERATORS = true
        commonSettings.SPACE_AROUND_BITWISE_OPERATORS = true
        commonSettings.SPACE_AFTER_COMMA = true
        commonSettings.SPACE_BEFORE_COMMA = false
        commonSettings.SPACE_BEFORE_METHOD_CALL_PARENTHESES = false
        commonSettings.SPACE_BEFORE_METHOD_PARENTHESES = false
        commonSettings.SPACE_WITHIN_PARENTHESES = false
        commonSettings.SPACE_WITHIN_BRACKETS = false
        commonSettings.SPACE_WITHIN_BRACES = false

        commonSettings.KEEP_BLANK_LINES_IN_CODE = 1
        commonSettings.KEEP_BLANK_LINES_IN_DECLARATIONS = 1
        commonSettings.KEEP_BLANK_LINES_BEFORE_RBRACE = 0
        commonSettings.KEEP_LINE_BREAKS = true
    }

    fun customizeSettings(consumer: CodeStyleSettingsCustomizable, settingsType: SettingsType) {
        when (settingsType) {
            SettingsType.SPACING_SETTINGS -> {
                consumer.showStandardOptions(
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_AROUND_ASSIGNMENT_OPERATORS.name,
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_AROUND_LOGICAL_OPERATORS.name,
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_AROUND_EQUALITY_OPERATORS.name,
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_AROUND_RELATIONAL_OPERATORS.name,
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_AROUND_ADDITIVE_OPERATORS.name,
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_AROUND_MULTIPLICATIVE_OPERATORS.name,
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_AROUND_BITWISE_OPERATORS.name,
                )

                consumer.showStandardOptions(
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_AFTER_COMMA.name,
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_BEFORE_COMMA.name,
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_BEFORE_METHOD_CALL_PARENTHESES.name,
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_BEFORE_METHOD_PARENTHESES.name,
                )

                consumer.showStandardOptions(
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_WITHIN_PARENTHESES.name,
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_WITHIN_BRACKETS.name,
                    CodeStyleSettingsCustomizable.SpacingOption.SPACE_WITHIN_BRACES.name,
                )
            }

            SettingsType.BLANK_LINES_SETTINGS -> {
                consumer.showStandardOptions(
                    CodeStyleSettingsCustomizable.BlankLinesOption.KEEP_BLANK_LINES_IN_CODE.name,
                    CodeStyleSettingsCustomizable.BlankLinesOption.KEEP_BLANK_LINES_IN_DECLARATIONS.name,
                    CodeStyleSettingsCustomizable.BlankLinesOption.KEEP_BLANK_LINES_BEFORE_RBRACE.name,
                )
            }

            else -> {}
        }
    }

    fun createIndentOptionsEditor(): IndentOptionsEditor = SmartIndentOptionsEditor()
}
