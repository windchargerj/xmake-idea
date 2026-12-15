package io.xmake.lang.xmake.ide.settings

import com.intellij.application.options.CodeStyleAbstractConfigurable
import com.intellij.application.options.SmartIndentOptionsEditor
import com.intellij.application.options.TabbedLanguageCodeStylePanel
import com.intellij.psi.codeStyle.CodeStyleSettings
import com.intellij.psi.codeStyle.CodeStyleSettingsManager
import com.intellij.psi.codeStyle.LanguageCodeStyleSettingsProvider
import com.intellij.psi.codeStyle.LanguageCodeStyleSettingsProvider.SettingsType
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeLanguage
import java.lang.reflect.Modifier

class XMakeCodeStyleUiTest : XMakeTestCase() {

    fun testRegisteredProviderCreatesMovedConfigurable() {
        val provider = XMakeCodeStyleSettingsProvider()
        val configurable = provider.createConfigurable(
            CodeStyleSettingsManager.createTestSettings(null),
            CodeStyleSettingsManager.createTestSettings(null)
        )

        assertSame(XMakeLanguage.INSTANCE, provider.language)
        assertEquals(
            XMakeCodeStyleSettingsProvider::class.java,
            LanguageCodeStyleSettingsProvider.forLanguage(XMakeLanguage.INSTANCE)?.javaClass
        )
        assertTrue(configurable is XMakeCodeStyleConfigurable)
        assertEquals("XMake Lua", configurable.displayName)
        assertEquals("reference.settingsdialog.codestyle.xmake", configurable.helpTopic)
    }

    fun testRegisteredProviderStaysStatelessAndCreatesFreshUiObjects() {
        val providerClass = XMakeCodeStyleSettingsProvider::class.java
        assertTrue(LanguageCodeStyleSettingsProvider::class.java.isAssignableFrom(providerClass))
        assertTrue(Modifier.isPublic(providerClass.modifiers))
        assertTrue(Modifier.isPublic(providerClass.getDeclaredConstructor().modifiers))
        assertTrue(providerClass.declaredFields.isEmpty())

        val provider = XMakeCodeStyleSettingsProvider()
        val firstEditor = provider.indentOptionsEditor
        val secondEditor = provider.indentOptionsEditor
        assertTrue(firstEditor is SmartIndentOptionsEditor)
        assertTrue(secondEditor is SmartIndentOptionsEditor)
        assertNotSame(firstEditor, secondEditor)

        val firstConfigurable = provider.createConfigurable(
            CodeStyleSettingsManager.createTestSettings(null),
            CodeStyleSettingsManager.createTestSettings(null)
        )
        val secondConfigurable = provider.createConfigurable(
            CodeStyleSettingsManager.createTestSettings(null),
            CodeStyleSettingsManager.createTestSettings(null)
        )
        assertNotSame(firstConfigurable, secondConfigurable)
    }

    fun testXmakeCodeSamplesRemainExact() {
        val provider = XMakeCodeStyleSettingsProvider()

        assertEquals(INDENT_SAMPLE, provider.getCodeSample(SettingsType.INDENT_SETTINGS))
        assertEquals(SPACING_SAMPLE, provider.getCodeSample(SettingsType.SPACING_SETTINGS))
        assertEquals(BLANK_LINES_SAMPLE, provider.getCodeSample(SettingsType.BLANK_LINES_SETTINGS))
        assertEquals(DEFAULT_SAMPLE, provider.getCodeSample(SettingsType.WRAPPING_AND_BRACES_SETTINGS))
    }

    fun testMovedUiClassesKeepPlatformBaseTypesAndConstructorShape() {
        assertTrue(CodeStyleAbstractConfigurable::class.java.isAssignableFrom(XMakeCodeStyleConfigurable::class.java))
        assertTrue(TabbedLanguageCodeStylePanel::class.java.isAssignableFrom(XMakeCodeStylePanel::class.java))

        val expectedParameters = listOf(CodeStyleSettings::class.java, CodeStyleSettings::class.java)
        assertEquals(
            expectedParameters,
            XMakeCodeStyleConfigurable::class.java.declaredConstructors.single().parameterTypes.toList()
        )
        assertEquals(
            expectedParameters,
            XMakeCodeStylePanel::class.java.declaredConstructors.single().parameterTypes.toList()
        )
    }

    private companion object {
        val DEFAULT_SAMPLE = """
target("test")
    set_kind("binary")
    add_files("src/*.c")
    add_includedirs("include")

    if is_mode("debug") then
        add_defines("DEBUG")
    end
target_end()

local sources = {"a.c", "b.c", "c.c"}
for _, source in ipairs(sources) do
    print("Compiling: " .. source)
end
""".trimIndent()

        val INDENT_SAMPLE = """
target("example")
    set_kind("binary")
    add_files("src/*.c")

    on_load(function(target)
        if is_mode("debug") then
            target:add("defines", "DEBUG")
        end
    end)

    after_build(function(target)
        print("Build completed!")
    end)
target_end()
""".trimIndent()

        val SPACING_SAMPLE = """
-- Assignment and arithmetic operators
local x = 1 + 2
local y = x * 3 - 1
local z = y / 2 % 3
local pow = x ^ 2
local neg = -x
local mask = ~bits

-- Relational and equality operators
if x > 0 and y <= 10 then
    print(x == y)
end

-- Bitwise operators
local bits = x & 0xFF | y << 2

-- Tables and function calls
local t = {a = 1, b = 2, c = 3}
local arr = {1, 2, 3, 4, 5}
print(t[1], arr[2])

-- String concatenation
local str = "Hello" .. " " .. "World"

-- Function definition
function add(a, b)
    return a + b
end
""".trimIndent()

        val BLANK_LINES_SAMPLE = """
-- Module definition
local module = {}


function module.init()
    print("Initializing...")
end


function module.run()
    print("Running...")
end


function module.cleanup()
    print("Cleaning up...")
end


return module
""".trimIndent()
    }
}
