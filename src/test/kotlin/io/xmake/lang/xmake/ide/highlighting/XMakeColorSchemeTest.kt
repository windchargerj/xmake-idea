package io.xmake.lang.xmake.ide.highlighting

import io.xmake.lang.lua.editor.highlighting.LuaTextAttributes
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import junit.framework.TestCase
import kotlin.math.pow
import org.w3c.dom.Element

/**
 * Theme contract coverage for the bundled xmake color schemes.
 *
 * These tests protect editor presentation choices and stale key cleanup rather
 * than xmake language behavior. Both the light and the dark scheme are checked,
 * because the platform's light defaults leave the Xmake-specific categories
 * colorless.
 */
class XMakeColorSchemeTest : TestCase() {

    fun testEverySchemeCoversEveryXmakeAttribute() {
        schemes.forEach { (schemeName, options) ->
            val expectedKeys = schemeAttributeKeys

            assertTrue(
                "Missing $schemeName text attributes: ${(expectedKeys - options.keys).sorted()}",
                options.keys.containsAll(expectedKeys)
            )

            val unexpectedKeys = options.keys
                .filter { it.startsWith("XMAKE_LUA_") }
                .toSet() - expectedKeys
            assertTrue("Unexpected stale $schemeName text attributes: ${unexpectedKeys.sorted()}", unexpectedKeys.isEmpty())
        }
    }

    fun testEverySemanticAttributeHasAForegroundOrABase() {
        schemes.forEach { (schemeName, options) ->
            semanticAttributes.forEach { key ->
                val option = options.getValue(key.externalName)
                assertTrue(
                    "$schemeName ${key.externalName} should configure a foreground or inherit a base",
                    option.foreground != null || option.baseAttributes != null
                )
            }
        }
    }

    fun testInheritedAttributesNameTheRealPlatformKey() {
        val validBases = setOf(
            "DEFAULT_FUNCTION_CALL",
            "DEFAULT_PREDEFINED_SYMBOL",
            "DEFAULT_CLASS_NAME",
            "DEFAULT_FUNCTION_DECLARATION",
            "DEFAULT_INSTANCE_FIELD",
            "DEFAULT_LOCAL_VARIABLE",
            "DEFAULT_PARAMETER",
            "DEFAULT_LABEL",
            "DEFAULT_METADATA",
        )

        schemes.forEach { (schemeName, options) ->
            options.values
                .mapNotNull { it.baseAttributes }
                .forEach { base ->
                    assertTrue("$schemeName inherits unknown base $base", base in validBases)
                }
        }
    }

    fun testLightSchemeColorsTheCategoriesThePlatformLeavesColorless() {
        val options = loadSchemeOptions("xmake-lua-light.xml")

        val expectedForegrounds = mapOf(
            XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL to "7a5c00",
            XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API to "9b2d44",
            XMakeTextAttributes.XMAKE_LUA_FUNCTION_DECLARATION to "005cc2",
            XMakeTextAttributes.XMAKE_LUA_TABLE_KEY to "7c4dab",
        )

        expectedForegrounds.forEach { (key, foreground) ->
            assertEquals(
                "Light ${key.externalName} should be visible",
                foreground,
                options.getValue(key.externalName).foreground,
            )
        }
    }

    /** Three colours and two weights, each with one meaning, in both themes: a scope is bold
     *  structure in a colour of its own, a DSL call is italic in a warm colour, a name xmake
     *  provides is italic in the text colour, a key of a table is regular in the one dusty or
     *  deep colour. Strings, numbers and keywords stay the theme's. */
    fun testBothSchemesGiveEachCategoryItsOwnLook() {
        val (light, dark) = listOf("xmake-lua-light.xml", "xmake-lua-darcula.xml").map(::loadSchemeOptions)

        assertEquals("9b2d44", light.getValue(XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API.externalName).foreground)
        assertEquals("81cfe0", dark.getValue(XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API.externalName).foreground)
        assertEquals("dedc96", dark.getValue(XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL.externalName).foreground)

        listOf(
            XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL,
            XMakeTextAttributes.XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL,
            XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL,
        ).forEach { key ->
            listOf(light, dark).forEach { options ->
                val builtin = options.getValue(key.externalName)
                assertNull("A name xmake provides takes no colour of its own: ${key.externalName}", builtin.foreground)
                assertEquals("It is italic, as a predefined symbol is: ${key.externalName}", "2", builtin.fontType)
                assertEquals("DEFAULT_PREDEFINED_SYMBOL", builtin.baseAttributes)
            }
        }

        listOf(light, dark).forEach { options ->
            val dsl = options.getValue(XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL.externalName)
            assertEquals("A DSL call is italic", "2", dsl.fontType)
            val scope = options.getValue(XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API.externalName)
            assertEquals("A scope is bold", "1", scope.fontType)
            val key = options.getValue(XMakeTextAttributes.XMAKE_LUA_TABLE_KEY.externalName)
            assertNull("A key of a table is regular", key.fontType)

            assertFalse(
                "Scope, DSL call and key each take a colour of their own",
                dsl.foreground == scope.foreground || dsl.foreground == key.foreground || scope.foreground == key.foreground,
            )
        }
    }

    /** The scope colour keeps its distance from what the theme already colours. Measured in
     *  OKLab on the schemes the plugin ships for: in the dark one the cyan is 0.124 from the
     *  theme's cyan numbers and 0.130 from its blue function declarations, where the earlier
     *  84b7c7 was 0.085 from the numbers and 0.021 under a red-green deficiency. In the light
     *  one the crimson is 0.153 from everything; the earlier teal was 0.081 from the function
     *  declarations. The numbers here are the lower bounds those measurements leave. */
    fun testTheScopeColourStandsApartFromTheColoursOfTheTheme() {
        assertTrue(okLabDistance("81cfe0", "2aacb8") >= 0.12)
        assertTrue(okLabDistance("81cfe0", "56a8f5") >= 0.12)
        assertTrue(okLabDistance("9b2d44", "00627a") >= 0.14)
        assertTrue(okLabDistance("9b2d44", "871094") >= 0.14)
    }

    /** A DSL call is yellow, not amber. The user rejected the amber at hue 92, which reads as a
     *  lighter coat of the theme's orange keyword. Hue 107 is a yellow of its own. The saturated
     *  and the rose rounds that followed were both rejected, and red is reserved for errors, so
     *  this is the accepted weight. The bounds are what was measured for dedc96: 0.197 to the
     *  keyword, 0.209 to the strings, 0.153 to the scope, 0.201 to the key, and at least 0.129
     *  under a colour-vision deficiency. */
    fun testTheDslCallIsAYellowApartFromTheTheme() {
        val dsl = "dedc96"

        val hue = okLchHue(dsl)
        assertTrue("DSL hue $hue should be yellow and not amber", hue in 100.0..115.0)

        assertTrue(okLabDistance(dsl, "cf8e6d") >= 0.18)
        assertTrue(okLabDistance(dsl, "6aab73") >= 0.19)
        assertTrue(okLabDistance(dsl, "81cfe0") >= 0.14)
        assertTrue(okLabDistance(dsl, "c39bb9") >= 0.18)
    }

    private fun okLabDistance(first: String, second: String): Double {
        val firstLab = okLab(first)
        val secondLab = okLab(second)
        return Math.sqrt(firstLab.zip(secondLab).sumOf { (a, b) -> (a - b) * (a - b) })
    }

    /** Hue angle in degrees. Amber sits near 92 and yellow near 106. */
    private fun okLchHue(hex: String): Double {
        val lab = okLab(hex)
        return (Math.toDegrees(Math.atan2(lab[2], lab[1])) + 360.0) % 360.0
    }

    private fun okLab(hex: String): DoubleArray {
        fun linear(channel: Double) = if (channel <= 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055). pow(2.4)
        val rgb = hex.chunked(2).map { it.toInt(16) / 255.0 }.toDoubleArray()
        val r = linear(rgb[0]); val g = linear(rgb[1]); val b = linear(rgb[2])
        val l = 0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b
        val m = 0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b
        val s = 0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b
        val l3 = Math.cbrt(l); val m3 = Math.cbrt(m); val s3 = Math.cbrt(s)
        return doubleArrayOf(
            0.2104542553 * l3 + 0.7936177850 * m3 - 0.0040720468 * s3,
            1.9779984951 * l3 - 2.4285922050 * m3 + 0.4505937099 * s3,
            0.0259040371 * l3 + 0.7827717662 * m3 - 0.8086757660 * s3,
        )
    }


    private val schemes: Map<String, Map<String, SchemeOption>>
        get() = mapOf(
            "light" to loadSchemeOptions("xmake-lua-light.xml"),
            "darcula" to loadSchemeOptions("xmake-lua-darcula.xml"),
        )

    private fun loadSchemeOptions(resource: String): Map<String, SchemeOption> {
        val stream = javaClass.classLoader.getResourceAsStream("colorSchemes/$resource")
            ?: throw AssertionError("Unable to load color scheme resource $resource")
        return stream.use(::parseSchemeOptions)
    }

    private fun parseSchemeOptions(stream: InputStream): Map<String, SchemeOption> {
        val factory = DocumentBuilderFactory.newInstance()
        val builder = factory.newDocumentBuilder()
        val document = builder.parse(stream)
        val nodes = document.getElementsByTagName("option")
        val result = linkedMapOf<String, SchemeOption>()

        for (index in 0 until nodes.length) {
            val option = nodes.item(index) as? Element ?: continue
            val name = option.getAttribute("name")
            if (!name.startsWith("XMAKE_LUA_")) {
                continue
            }
            val baseAttributes = option.getAttribute("baseAttributes").takeIf(String::isNotBlank)
            val foreground = findOptionValue(option, "FOREGROUND")
            val fontType = findOptionValue(option, "FONT_TYPE")
            val effectType = findOptionValue(option, "EFFECT_TYPE")
            val effectColor = findOptionValue(option, "EFFECT_COLOR")
            result[name] = SchemeOption(baseAttributes, foreground, fontType, effectType, effectColor)
        }

        return result
    }

    private fun findOptionValue(option: Element, name: String): String? {
        val nodes = option.getElementsByTagName("option")
        for (index in 0 until nodes.length) {
            val child = nodes.item(index) as? Element ?: continue
            if (child.getAttribute("name") == name) {
                return child.getAttribute("value")
            }
        }
        return null
    }

    private data class SchemeOption(
        val baseAttributes: String?,
        val foreground: String?,
        val fontType: String?,
        val effectType: String?,
        val effectColor: String?,
    )

    private val semanticAttributes = listOf(
        XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL,
        XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL,
        XMakeTextAttributes.XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL,
        XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL,
        XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL,
        XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API,
        XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD,
        XMakeTextAttributes.XMAKE_LUA_FUNCTION_DECLARATION,
        XMakeTextAttributes.XMAKE_LUA_TABLE_KEY,
        XMakeTextAttributes.XMAKE_LUA_TABLE_FIELD,
        XMakeTextAttributes.XMAKE_LUA_LOCAL_VARIABLE,
        XMakeTextAttributes.XMAKE_LUA_PARAMETER,
        XMakeTextAttributes.XMAKE_LUA_LABEL,
    )

    private val schemeAttributeKeys: Set<String>
        get() = semanticAttributes.mapTo(linkedSetOf()) { it.externalName }
}
