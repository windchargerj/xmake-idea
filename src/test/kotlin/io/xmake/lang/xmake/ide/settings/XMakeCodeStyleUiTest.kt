package io.xmake.lang.xmake.ide.settings

import com.intellij.application.options.SmartIndentOptionsEditor
import com.intellij.psi.codeStyle.CodeStyleSettings
import com.intellij.psi.codeStyle.CodeStyleSettingsManager
import com.intellij.psi.codeStyle.LanguageCodeStyleSettingsProvider
import com.intellij.psi.codeStyle.LanguageCodeStyleSettingsProvider.SettingsType
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeLanguage

class XMakeCodeStyleUiTest : XMakeTestCase() {

    private fun registeredProvider(): XMakeCodeStyleSettingsProvider =
        requireNotNull(LanguageCodeStyleSettingsProvider.forLanguage(XMakeLanguage.INSTANCE) as? XMakeCodeStyleSettingsProvider)

    fun testRegisteredProviderOpensTheXmakeSettingsPage() {
        val provider = registeredProvider()
        val settings = CodeStyleSettingsManager.createTestSettings(null)
        val configurable = provider.createConfigurable(settings, CodeStyleSettingsManager.createTestSettings(settings))
        try {
            assertSame(XMakeLanguage.INSTANCE, provider.language)
            assertTrue(configurable is XMakeCodeStyleConfigurable)
            assertEquals("XMake Lua", configurable.displayName)
            assertEquals("reference.settingsdialog.codestyle.xmake", configurable.helpTopic)
            assertNotNull(configurable.createComponent())
            configurable.reset()
            assertFalse(configurable.isModified)
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testRegisteredProviderKeepsIndentEditorsIndependent() {
        val provider = registeredProvider()
        val first = provider.indentOptionsEditor
        val second = provider.indentOptionsEditor
        assertTrue(first is SmartIndentOptionsEditor)
        assertTrue(second is SmartIndentOptionsEditor)
        assertNotSame(first, second)

        val settings = CodeStyleSettingsManager.createTestSettings(null)
        val defaults = settings.xmakeIndent()
        val custom = CodeStyleSettingsManager.createTestSettings(settings).xmakeIndent().apply { INDENT_SIZE = 2 }
        assertNotSame(first.createPanel(), second.createPanel())
        first.reset(settings, custom)
        second.reset(settings, defaults)
        assertTrue(first.isModified(settings, defaults))
        assertFalse(second.isModified(settings, defaults))
        val saved = CodeStyleSettingsManager.createTestSettings(settings).xmakeIndent()
        first.apply(settings, saved)
        assertEquals(2, saved.INDENT_SIZE)
        assertEquals(4, defaults.INDENT_SIZE)
        assertFalse(first.isModified(settings, saved))
        assertTrue(second.isModified(settings, saved))
    }

    fun testXmakeCodeSamplesRemainExact() {
        val provider = registeredProvider()

        assertEquals(INDENT_SAMPLE, provider.getCodeSample(SettingsType.INDENT_SETTINGS))
        assertEquals(SPACING_SAMPLE, provider.getCodeSample(SettingsType.SPACING_SETTINGS))
        assertEquals(BLANK_LINES_SAMPLE, provider.getCodeSample(SettingsType.BLANK_LINES_SETTINGS))
        assertEquals(DEFAULT_SAMPLE, provider.getCodeSample(SettingsType.WRAPPING_AND_BRACES_SETTINGS))
    }

    fun testSettingsPagesApplyAndResetIndentationIndependently() {
        val provider = registeredProvider()
        val firstSettings = CodeStyleSettingsManager.createTestSettings(null)
        val secondSettings = CodeStyleSettingsManager.createTestSettings(firstSettings)
        val first = provider.createConfigurable(firstSettings, CodeStyleSettingsManager.createTestSettings(firstSettings))
        val second = provider.createConfigurable(secondSettings, CodeStyleSettingsManager.createTestSettings(secondSettings))
        try {
            assertNotSame(first, second)
            assertNotSame(first.createComponent(), second.createComponent())
            first.reset()
            second.reset()
            val changed = CodeStyleSettingsManager.createTestSettings(firstSettings)
            changed.xmakeIndent().INDENT_SIZE = 2
            first.reset(changed)
            assertTrue(first.isModified)
            assertFalse(second.isModified)
            assertEquals(4, firstSettings.xmakeIndent().INDENT_SIZE)
            first.apply()
            assertEquals(2, firstSettings.xmakeIndent().INDENT_SIZE)
            assertFalse(first.isModified)
            assertEquals(4, secondSettings.xmakeIndent().INDENT_SIZE)
            second.reset(changed)
            assertTrue(second.isModified)
            second.reset()
            assertFalse(second.isModified)
            assertEquals(4, secondSettings.xmakeIndent().INDENT_SIZE)
        } finally {
            second.disposeUIResources()
            first.disposeUIResources()
        }
    }

    private fun CodeStyleSettings.xmakeIndent() =
        requireNotNull(getCommonSettings(XMakeLanguage.INSTANCE).indentOptions)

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
