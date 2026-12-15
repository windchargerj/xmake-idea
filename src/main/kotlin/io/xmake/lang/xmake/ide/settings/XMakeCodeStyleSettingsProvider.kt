package io.xmake.lang.xmake.ide.settings

import com.intellij.application.options.IndentOptionsEditor
import com.intellij.lang.Language
import com.intellij.psi.codeStyle.CodeStyleConfigurable
import com.intellij.psi.codeStyle.CodeStyleSettings
import com.intellij.psi.codeStyle.CodeStyleSettingsCustomizable
import com.intellij.psi.codeStyle.CommonCodeStyleSettings
import com.intellij.psi.codeStyle.LanguageCodeStyleSettingsProvider
import io.xmake.lang.lua.editor.formatting.LuaCodeStyleSettings
import io.xmake.lang.xmake.language.XMakeLanguage

class XMakeCodeStyleSettingsProvider : LanguageCodeStyleSettingsProvider() {
    override fun customizeDefaults(
        commonSettings: CommonCodeStyleSettings,
        indentOptions: CommonCodeStyleSettings.IndentOptions
    ) {
        LuaCodeStyleSettings.customizeDefaults(commonSettings, indentOptions)
    }

    override fun customizeSettings(consumer: CodeStyleSettingsCustomizable, settingsType: SettingsType) {
        LuaCodeStyleSettings.customizeSettings(consumer, settingsType)
    }

    override fun getIndentOptionsEditor(): IndentOptionsEditor {
        return LuaCodeStyleSettings.createIndentOptionsEditor()
    }

    override fun getLanguage(): Language {
        return XMakeLanguage.INSTANCE
    }

    override fun createConfigurable(
        baseSettings: CodeStyleSettings,
        modelSettings: CodeStyleSettings
    ): CodeStyleConfigurable {
        return XMakeCodeStyleConfigurable(baseSettings, modelSettings)
    }

    override fun getCodeSample(settingsType: SettingsType): String {
        return when (settingsType) {
            SettingsType.INDENT_SETTINGS -> INDENT_SAMPLE
            SettingsType.SPACING_SETTINGS -> SPACING_SAMPLE
            SettingsType.BLANK_LINES_SETTINGS -> BLANK_LINES_SAMPLE
            else -> DEFAULT_SAMPLE
        }
    }
}

private val DEFAULT_SAMPLE = """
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

private val INDENT_SAMPLE = """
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

private val SPACING_SAMPLE = """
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

private val BLANK_LINES_SAMPLE = """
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
