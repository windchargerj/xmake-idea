package io.xmake.lang.lua.editor.formatting

import com.intellij.application.options.SmartIndentOptionsEditor
import com.intellij.psi.codeStyle.CodeStyleSettingsCustomizable
import com.intellij.psi.codeStyle.CodeStyleSettingsManager
import com.intellij.psi.codeStyle.CommonCodeStyleSettings
import com.intellij.psi.codeStyle.LanguageCodeStyleSettingsProvider.SettingsType
import io.xmake.lang.xmake.language.XMakeLanguage
import java.lang.reflect.Proxy
import junit.framework.TestCase

class LuaCodeStyleSettingsTest : TestCase() {

    fun testDefaultsRemainExact() {
        val commonSettings = CodeStyleSettingsManager.createTestSettings(null).getCommonSettings(XMakeLanguage.INSTANCE)
        val indentOptions = CommonCodeStyleSettings.IndentOptions()

        LuaCodeStyleSettings.customizeDefaults(commonSettings, indentOptions)

        assertEquals(4, indentOptions.INDENT_SIZE)
        assertEquals(4, indentOptions.TAB_SIZE)
        assertEquals(4, indentOptions.CONTINUATION_INDENT_SIZE)
        assertFalse(indentOptions.KEEP_INDENTS_ON_EMPTY_LINES)
        assertFalse(indentOptions.USE_TAB_CHARACTER)

        assertTrue(commonSettings.SPACE_AROUND_ASSIGNMENT_OPERATORS)
        assertTrue(commonSettings.SPACE_AROUND_LOGICAL_OPERATORS)
        assertTrue(commonSettings.SPACE_AROUND_EQUALITY_OPERATORS)
        assertTrue(commonSettings.SPACE_AROUND_RELATIONAL_OPERATORS)
        assertTrue(commonSettings.SPACE_AROUND_ADDITIVE_OPERATORS)
        assertTrue(commonSettings.SPACE_AROUND_MULTIPLICATIVE_OPERATORS)
        assertTrue(commonSettings.SPACE_AROUND_BITWISE_OPERATORS)
        assertTrue(commonSettings.SPACE_AFTER_COMMA)
        assertFalse(commonSettings.SPACE_BEFORE_COMMA)
        assertFalse(commonSettings.SPACE_BEFORE_METHOD_CALL_PARENTHESES)
        assertFalse(commonSettings.SPACE_BEFORE_METHOD_PARENTHESES)
        assertFalse(commonSettings.SPACE_WITHIN_PARENTHESES)
        assertFalse(commonSettings.SPACE_WITHIN_BRACKETS)
        assertFalse(commonSettings.SPACE_WITHIN_BRACES)

        assertEquals(1, commonSettings.KEEP_BLANK_LINES_IN_CODE)
        assertEquals(1, commonSettings.KEEP_BLANK_LINES_IN_DECLARATIONS)
        assertEquals(0, commonSettings.KEEP_BLANK_LINES_BEFORE_RBRACE)
        assertTrue(commonSettings.KEEP_LINE_BREAKS)
    }

    fun testVisibleOptionsRemainExact() {
        assertEquals(
            listOf(
                "SPACE_AROUND_ASSIGNMENT_OPERATORS",
                "SPACE_AROUND_LOGICAL_OPERATORS",
                "SPACE_AROUND_EQUALITY_OPERATORS",
                "SPACE_AROUND_RELATIONAL_OPERATORS",
                "SPACE_AROUND_ADDITIVE_OPERATORS",
                "SPACE_AROUND_MULTIPLICATIVE_OPERATORS",
                "SPACE_AROUND_BITWISE_OPERATORS",
                "SPACE_AFTER_COMMA",
                "SPACE_BEFORE_COMMA",
                "SPACE_BEFORE_METHOD_CALL_PARENTHESES",
                "SPACE_BEFORE_METHOD_PARENTHESES",
                "SPACE_WITHIN_PARENTHESES",
                "SPACE_WITHIN_BRACKETS",
                "SPACE_WITHIN_BRACES"
            ),
            visibleOptions(SettingsType.SPACING_SETTINGS)
        )
        assertEquals(
            listOf(
                "KEEP_BLANK_LINES_IN_CODE",
                "KEEP_BLANK_LINES_IN_DECLARATIONS",
                "KEEP_BLANK_LINES_BEFORE_RBRACE"
            ),
            visibleOptions(SettingsType.BLANK_LINES_SETTINGS)
        )
        assertTrue(visibleOptions(SettingsType.INDENT_SETTINGS).isEmpty())
    }

    fun testIndentEditorsAreFreshSmartEditors() {
        val first = LuaCodeStyleSettings.createIndentOptionsEditor()
        val second = LuaCodeStyleSettings.createIndentOptionsEditor()

        assertTrue(first is SmartIndentOptionsEditor)
        assertTrue(second is SmartIndentOptionsEditor)
        assertNotSame(first, second)
    }

    private fun visibleOptions(settingsType: SettingsType): List<String> {
        val result = mutableListOf<String>()
        val consumer = Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(CodeStyleSettingsCustomizable::class.java)
        ) { _, method, arguments ->
            if (method.name == "showStandardOptions") {
                result += (arguments?.singleOrNull() as? Array<*>)
                    ?.filterIsInstance<String>()
                    .orEmpty()
            }
            null
        } as CodeStyleSettingsCustomizable

        LuaCodeStyleSettings.customizeSettings(consumer, settingsType)
        return result
    }
}
