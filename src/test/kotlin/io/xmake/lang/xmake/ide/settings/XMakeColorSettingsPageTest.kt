package io.xmake.lang.xmake.ide.settings

import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.options.colors.ColorSettingsPage
import io.xmake.icons.XMakeIcons
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.editor.highlighting.LuaTextAttributes
import io.xmake.lang.xmake.ide.highlighting.XMakeTextAttributes

class XMakeColorSettingsPageTest : XMakeTestCase() {

    fun testRegisteredPageKeepsPresentationAndHighlightingMetadata() {
        val page = ColorSettingsPage.EP_NAME.extensionList.single { it.displayName == "XMake Lua" }
        val highlighter = page.highlighter
        val lexer = highlighter.highlightingLexer
        lexer.start("local value = 1")

        assertSame(XMakeIcons.XMAKE, page.icon)
        assertEquals("local", lexer.tokenText)
        assertContainsElements(highlighter.getTokenHighlights(requireNotNull(lexer.tokenType)).toList(), LuaTextAttributes.KEYWORD)
        assertEquals(expectedTagMap, page.additionalHighlightingTagToDescriptorMap)
        assertEquals(
            expectedDescriptors,
            page.attributeDescriptors.map { descriptor -> descriptor.displayName to descriptor.key }
        )
        assertTrue(page.colorDescriptors.isEmpty())

        val demoTags = TAG_PATTERN.findAll(page.demoText)
            .map { match -> match.groupValues[1] }
            .toSet()
        assertEquals("every semantic category should appear in the demo", expectedTagMap.keys, demoTags)
        demoTags.forEach { tag ->
            assertTrue("demo should open tag $tag", page.demoText.contains("<$tag>"))
            assertTrue("demo should close tag $tag", page.demoText.contains("</$tag>"))
        }
    }

    private companion object {
        val TAG_PATTERN = Regex("""</?([A-Za-z][A-Za-z0-9]*)>""")

        val expectedTagMap: Map<String, TextAttributesKey> = mapOf(
            "luaFunction" to XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL,
            "descriptionBuiltinFunction" to XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL,
            "scriptBuiltinFunction" to XMakeTextAttributes.XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL,
            "descriptionApi" to XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL,
            "scriptApi" to XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL,
            "configurationDomain" to XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API,
            "instanceMethod" to XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD,
            "functionDecl" to XMakeTextAttributes.XMAKE_LUA_FUNCTION_DECLARATION,
            "tableKey" to XMakeTextAttributes.XMAKE_LUA_TABLE_KEY,
            "tableField" to XMakeTextAttributes.XMAKE_LUA_TABLE_FIELD,
            "localVar" to XMakeTextAttributes.XMAKE_LUA_LOCAL_VARIABLE,
            "parameter" to XMakeTextAttributes.XMAKE_LUA_PARAMETER,
            "label" to XMakeTextAttributes.XMAKE_LUA_LABEL
        )

        val expectedDescriptors = listOf(
            "Keyword" to LuaTextAttributes.KEYWORD,
            "String" to LuaTextAttributes.STRING,
            "Number" to LuaTextAttributes.NUMBER,
            "Comment" to LuaTextAttributes.COMMENT,
            "Identifier" to LuaTextAttributes.IDENTIFIER,
            "Operation sign" to LuaTextAttributes.OPERATION_SIGN,
            "Brackets" to LuaTextAttributes.BRACKETS,
            "Parentheses" to LuaTextAttributes.PARENTHESES,
            "Comma" to LuaTextAttributes.COMMA,
            "Dot" to LuaTextAttributes.DOT,
            "Bad token" to LuaTextAttributes.BAD_TOKEN,
            "Lua function call" to XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL,
            "Description builtin function call" to
                XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL,
            "Script builtin function call" to XMakeTextAttributes.XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL,
            "Description domain API call" to XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL,
            "Script domain API call" to XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL,
            "Function declaration" to XMakeTextAttributes.XMAKE_LUA_FUNCTION_DECLARATION,
            "Configuration domain API" to XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API,
            "Instance method call" to XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD,
            "Table key" to XMakeTextAttributes.XMAKE_LUA_TABLE_KEY,
            "Table field" to XMakeTextAttributes.XMAKE_LUA_TABLE_FIELD,
            "Local variable" to XMakeTextAttributes.XMAKE_LUA_LOCAL_VARIABLE,
            "Parameter" to XMakeTextAttributes.XMAKE_LUA_PARAMETER,
            "Label" to XMakeTextAttributes.XMAKE_LUA_LABEL
        )
    }
}
