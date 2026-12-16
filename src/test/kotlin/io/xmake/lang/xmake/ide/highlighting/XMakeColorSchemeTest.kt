package io.xmake.lang.xmake.ide.highlighting

import java.awt.Font
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import junit.framework.TestCase
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt
import org.w3c.dom.Element

/** Checks the Xmake attributes bundled for the platform's Default and Darcula schemes. */
class XMakeColorSchemeTest : TestCase() {

    private val light by lazy { loadSchemeOptions("xmake-lua-light.xml") }
    private val darcula by lazy { loadSchemeOptions("xmake-lua-darcula.xml") }
    private val schemes get() = mapOf("light" to light, "darcula" to darcula)

    private val scope = XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API.externalName
    private val dslCall = XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL.externalName
    private val tableKey = XMakeTextAttributes.XMAKE_LUA_TABLE_KEY.externalName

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
        assertEquals("7a5c00", light.foreground(dslCall))
        assertEquals("9b2d44", light.foreground(scope))
        assertEquals("005cc2", light.foreground(XMakeTextAttributes.XMAKE_LUA_FUNCTION_DECLARATION.externalName))
        assertEquals("7c4dab", light.foreground(tableKey))
    }

    fun testDarculaUsesTheXmakePalette() {
        assertEquals("81cfe0", darcula.foreground(scope))
        assertEquals("dedc96", darcula.foreground(dslCall))
        assertEquals("c39bb9", darcula.foreground(tableKey))
    }

    fun testBothSchemesGiveEachCategoryItsOwnLook() {
        val predefinedNames = listOf(
            XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL,
            XMakeTextAttributes.XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL,
            XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL,
        )
        for ((name, options) in schemes) {
            for (key in predefinedNames) {
                val builtin = options.getValue(key.externalName)
                val label = "$name ${key.externalName}"
                assertNull("$label should inherit its colour", builtin.foreground)
                assertEquals(label, Font.ITALIC, builtin.fontType)
                assertEquals(label, "DEFAULT_PREDEFINED_SYMBOL", builtin.baseAttributes)
            }

            assertEquals("$name DSL call", Font.ITALIC, options.getValue(dslCall).fontType)
            assertEquals("$name scope", Font.BOLD, options.getValue(scope).fontType)
            assertNull("$name table key should be regular", options.getValue(tableKey).fontType)

            val colours = setOf(options.foreground(scope), options.foreground(dslCall), options.foreground(tableKey))
            assertEquals("$name scope, DSL call and table key should have distinct colours", 3, colours.size)
        }
    }

    // Platform token colours are fixed references from the light and dark editor themes.
    // Read every Xmake colour in these comparisons from the bundled XML.
    fun testTheScopeColourStandsApartFromTheColoursOfTheTheme() {
        val darkScope = darcula.foreground(scope)
        assertMinimumDistance("Darcula scope and platform number", darkScope, "2aacb8", 0.12)
        assertMinimumDistance("Darcula scope and platform function declaration", darkScope, "56a8f5", 0.12)

        val lightScope = light.foreground(scope)
        assertMinimumDistance("Light scope and platform function declaration", lightScope, "00627a", 0.14)
        assertMinimumDistance("Light scope and platform instance field", lightScope, "871094", 0.14)
    }

    fun testTheDslCallIsAYellowApartFromTheTheme() {
        val dsl = darcula.foreground(dslCall)
        val hue = okLchHue(dsl)
        assertTrue("Darcula DSL call #$dsl should be yellow (OKLCH hue $hue°)", hue in 100.0..115.0)

        assertMinimumDistance("Darcula DSL call and platform keyword", dsl, "cf8e6d", 0.18)
        assertMinimumDistance("Darcula DSL call and platform string", dsl, "6aab73", 0.19)
        assertMinimumDistance("Darcula DSL call and scope", dsl, darcula.foreground(scope), 0.14)
        assertMinimumDistance("Darcula DSL call and table key", dsl, darcula.foreground(tableKey), 0.18)
    }

    private fun Map<String, SchemeOption>.foreground(name: String): String =
        requireNotNull(getValue(name).foreground) { "Missing foreground for $name" }

    private fun assertMinimumDistance(pair: String, first: String, second: String, minimum: Double) {
        val firstLab = okLab(first)
        val secondLab = okLab(second)
        val distance = sqrt(firstLab.zip(secondLab).sumOf { (a, b) -> (a - b) * (a - b) })
        assertTrue(
            "$pair (#$first, #$second) have OKLab distance $distance, expected at least $minimum",
            distance >= minimum,
        )
    }

    private fun okLchHue(hex: String): Double {
        val (_, a, b) = okLab(hex)
        return (Math.toDegrees(atan2(b, a)) + 360.0) % 360.0
    }

    private fun okLab(hex: String): DoubleArray {
        fun linear(channel: Double) =
            if (channel <= 0.04045) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)

        val (r, g, b) = hex.chunked(2).map { linear(it.toInt(16) / 255.0) }
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return doubleArrayOf(
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        )
    }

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
            val fontType = findOptionValue(option, "FONT_TYPE")?.toInt()
            result[name] = SchemeOption(baseAttributes, foreground, fontType)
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
        val fontType: Int?,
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
