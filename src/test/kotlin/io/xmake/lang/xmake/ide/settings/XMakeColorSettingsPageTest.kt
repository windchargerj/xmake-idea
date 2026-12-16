package io.xmake.lang.xmake.ide.settings

import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.options.colors.ColorSettingsPages
import com.intellij.openapi.util.TextRange
import io.xmake.icons.XMakeIcons
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.editor.highlighting.LuaTextAttributes
import io.xmake.lang.xmake.ide.highlighting.XMakeTextAttributes
import io.xmake.lang.xmake.language.XMakeLanguage

class XMakeColorSettingsPageTest : XMakeTestCase() {

    private fun registeredPage() =
        ColorSettingsPages.getInstance().registeredPages.single { it.displayName == XMakeLanguage.displayName }

    fun testLanguagePageUsesXMakeIconAndHighlightsLua() {
        val page = registeredPage()
        assertSame(XMakeIcons.XMAKE, page.icon)

        val highlighter = page.highlighter
        val lexer = highlighter.highlightingLexer
        lexer.start("local value = 1")
        assertEquals("local", lexer.tokenText)
        val colors = highlighter.getTokenHighlights(requireNotNull(lexer.tokenType))
        assertContainsElements(colors.toList(), LuaTextAttributes.KEYWORD)
    }

    fun testEachSyntaxAndSemanticColorCanBeEditedByADistinctName() {
        val page = registeredPage()
        assertTrue(page.colorDescriptors.isEmpty())

        val descriptors = page.attributeDescriptors
        val colors = syntaxColors + semanticColors
        assertEquals(colors, descriptors.map { it.key }.toSet())
        assertEquals("Each color should be listed once", colors.size, descriptors.size)

        val names = descriptors.map { it.displayName.trim().lowercase() }
        assertTrue("Every color needs a visible name", names.all { it.isNotBlank() })
        assertEquals("Color names must be distinguishable", names.size, names.distinct().size)
    }

    fun testXMakeSpecificColorsResolveToTheLanguagePage() {
        val page = registeredPage()
        val pages = ColorSettingsPages.getInstance()
        for (key in semanticColors + LuaTextAttributes.BAD_TOKEN) {
            val entry = requireNotNull(pages.getAttributeDescriptor(key)) { "No settings for $key" }
            assertSame("Settings page for $key", page, entry.first)
            assertEquals(key, entry.second.key)
        }
    }

    fun testPreviewShowsEverySemanticColorWhereTheEditorUsesIt() {
        val page = registeredPage()
        val tags = requireNotNull(page.additionalHighlightingTagToDescriptorMap)
        assertEquals(semanticColors, tags.values.toSet())
        assertEquals("Each semantic color needs a single tag", semanticColors.size, tags.size)

        val preview = mutableMapOf<TextRange, TextAttributesKey>()
        var removed = 0
        val source = taggedSpan.replace(page.demoText) { match ->
            val (tag, text) = match.destructured
            val range = TextRange.from(match.range.first - removed, text.length)
            preview[range] = tags.getValue(tag)
            removed += match.value.length - text.length
            text
        }
        assertFalse("Unpaired preview tags in $source", tagPattern.containsMatchIn(source))
        assertEquals("Missing semantic examples", semanticColors, preview.values.toSet())

        myFixture.configureByText("xmake.lua", source)
        val highlights = myFixture.doHighlighting()
            .filter { it.forcedTextAttributesKey in semanticColors }
            .groupBy({ TextRange(it.startOffset, it.endOffset) }, { it.forcedTextAttributesKey })
        val mismatches = preview.mapNotNull { (range, color) ->
            val actual = highlights[range].orEmpty().toSet()
            if (actual == setOf(color)) return@mapNotNull null
            "${range.substring(source)} $range expected $color, editor showed $actual"
        }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    private val taggedSpan = Regex("""<([^<>\s/]+)>([^<>]+)</\1>""")
    private val tagPattern = Regex("""</?[^<>\s/]+>""")

    private val syntaxColors = with(LuaTextAttributes) {
        setOf(KEYWORD, STRING, NUMBER, COMMENT, IDENTIFIER, OPERATION_SIGN, BRACKETS, PARENTHESES, COMMA, DOT, BAD_TOKEN)
    }

    private val semanticColors = with(XMakeTextAttributes) {
        setOf(
            XMAKE_LUA_FUNCTION_CALL,
            XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL,
            XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL,
            XMAKE_LUA_DESCRIPTION_API_CALL,
            XMAKE_LUA_SCRIPT_API_CALL,
            XMAKE_LUA_CONFIGURATION_DOMAIN_API,
            XMAKE_LUA_INSTANCE_METHOD,
            XMAKE_LUA_FUNCTION_DECLARATION,
            XMAKE_LUA_TABLE_KEY,
            XMAKE_LUA_TABLE_FIELD,
            XMAKE_LUA_LOCAL_VARIABLE,
            XMAKE_LUA_PARAMETER,
            XMAKE_LUA_LABEL,
        )
    }
}
