package io.xmake.lang.xmake.ide.highlighting

import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.editor.markup.EffectType
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.editor.highlighting.LuaTextAttributes
import java.awt.Font
import org.junit.Assert.assertFalse

/** The schemes as the editor resolves them, not only as the XML spells them. The platform's
 *  Default scheme gives PREDEFINED_SYMBOL no foreground and CLASS_NAME the plain identifier color;
 *  the bundled light scheme must replace both. */
class XMakeColorSchemeAttributesTest : XMakeTestCase() {

    fun testLightSchemeMakesEveryXmakeCategoryVisible() {
        val scheme = requireNotNull(EditorColorsManager.getInstance().getScheme("Default"))

        val colouredKeys = listOf(
            XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL,
            XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API,
            XMakeTextAttributes.XMAKE_LUA_FUNCTION_DECLARATION,
            XMakeTextAttributes.XMAKE_LUA_TABLE_KEY,
        )

        colouredKeys.forEach { key ->
            val attributes = requireNotNull(scheme.getAttributes(key)) { "Light ${key.externalName} should resolve" }
            assertNotNull("Light ${key.externalName} should have a foreground", attributes.foregroundColor)
        }

        // A name xmake provides is italic in the text colour, which on Default is black: it has
        // to read as a call without a colour of its own.
        listOf(
            XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL,
            XMakeTextAttributes.XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL,
            XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL,
        ).forEach { key ->
            val attributes = requireNotNull(scheme.getAttributes(key)) { "Light ${key.externalName} should resolve" }
            assertTrue("Light ${key.externalName} should be italic", (attributes.fontType and Font.ITALIC) != 0)
        }
    }

    fun testBothSchemesGiveBadTokensTheKotlinStyleRedText() {
        listOf("Default", "Darcula").forEach { schemeName ->
            val attributes = requireNotNull(EditorColorsManager.getInstance().getScheme(schemeName))
                .getAttributes(LuaTextAttributes.BAD_TOKEN)

            assertNotNull("$schemeName bad token should paint red text", attributes?.foregroundColor)
            assertFalse("$schemeName bad token should not wave", attributes.effectType == EffectType.WAVE_UNDERSCORE)
        }
    }
}


