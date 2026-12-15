package io.xmake.lang.xmake.ide.settings

import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.openapi.options.colors.AttributesDescriptor
import com.intellij.openapi.options.colors.ColorDescriptor
import com.intellij.openapi.options.colors.ColorSettingsPage
import io.xmake.icons.XMakeIcons
import io.xmake.lang.lua.editor.highlighting.LuaSyntaxHighlighter
import io.xmake.lang.lua.editor.highlighting.LuaTextAttributes
import io.xmake.lang.xmake.ide.highlighting.XMakeTextAttributes
import io.xmake.lang.xmake.language.XMakeLanguage
import javax.swing.Icon

class XMakeColorSettingsPage : ColorSettingsPage {
    override fun getAdditionalHighlightingTagToDescriptorMap(): Map<String, TextAttributesKey>? {
        return mapOf(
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
            "label" to XMakeTextAttributes.XMAKE_LUA_LABEL,
        )
    }

    override fun getIcon(): Icon {
        return XMakeIcons.XMAKE
    }

    override fun getHighlighter(): SyntaxHighlighter {
        return LuaSyntaxHighlighter(XMakeLanguage.INSTANCE)
    }

    override fun getDemoText(): String {
        return """
-- add target
            <configurationDomain>target</configurationDomain>("hello")

    -- set kind
    <descriptionApi>set_kind</descriptionApi>("binary")

    for _, <localVar>name</localVar> in <descriptionBuiltinFunction>ipairs</descriptionBuiltinFunction>({"src/main.c"}) do
        <descriptionApi>add_files</descriptionApi>(<localVar>name</localVar>)
    end

    -- add files
    <descriptionApi>add_files</descriptionApi>("src/*.c")

    -- hooks use script APIs
    <descriptionApi>after_build</descriptionApi>(function (<parameter>target</parameter>)
        local <localVar>j</localVar> = <scriptBuiltinFunction>import</scriptBuiltinFunction>("core.base.json", {<tableKey>alias</tableKey> = "j"})
        <scriptApi>raise</scriptApi>("build failed")
        local <localVar>payload</localVar> = {<tableKey>name</tableKey> = <parameter>target</parameter>:<instanceMethod>name</instanceMethod>()}
        local <localVar>home</localVar> = os.<luaFunction>getenv</luaFunction>("HOME")
        <localVar>j</localVar>.<luaFunction>encode</luaFunction>(<localVar>payload</localVar>)
        <localVar>payload</localVar>.<tableField>name</tableField> = "hello"
        goto <label>done</label>
        ::<label>done</label>::
    end)

local function <functionDecl>helper</functionDecl>(<parameter>message</parameter>)
    return <parameter>message</parameter>
end

<luaFunction>helper</luaFunction>("ok")

-- an unterminated string is a bad token
local unfinished = "src/*.c
"""
    }

    override fun getAttributeDescriptors(): Array<AttributesDescriptor> {
        return DESCRIPTORS
    }

    override fun getColorDescriptors(): Array<ColorDescriptor> {
        return ColorDescriptor.EMPTY_ARRAY
    }

    override fun getDisplayName(): String {
        return XMakeLanguage.displayName
    }

    companion object {
        private val DESCRIPTORS = arrayOf<AttributesDescriptor>(
            AttributesDescriptor("Keyword", LuaTextAttributes.KEYWORD),
            AttributesDescriptor("String", LuaTextAttributes.STRING),
            AttributesDescriptor("Number", LuaTextAttributes.NUMBER),
            AttributesDescriptor("Comment", LuaTextAttributes.COMMENT),
            AttributesDescriptor("Identifier", LuaTextAttributes.IDENTIFIER),
            AttributesDescriptor("Operation sign", LuaTextAttributes.OPERATION_SIGN),
            AttributesDescriptor("Brackets", LuaTextAttributes.BRACKETS),
            AttributesDescriptor("Parentheses", LuaTextAttributes.PARENTHESES),
            AttributesDescriptor("Comma", LuaTextAttributes.COMMA),
            AttributesDescriptor("Dot", LuaTextAttributes.DOT),
            AttributesDescriptor("Bad token", LuaTextAttributes.BAD_TOKEN),
            AttributesDescriptor("Lua function call", XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL),
            AttributesDescriptor(
                "Description builtin function call",
                XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL
            ),
            AttributesDescriptor("Script builtin function call", XMakeTextAttributes.XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL),
            AttributesDescriptor("Description domain API call", XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL),
            AttributesDescriptor("Script domain API call", XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL),
            AttributesDescriptor("Function declaration", XMakeTextAttributes.XMAKE_LUA_FUNCTION_DECLARATION),
            AttributesDescriptor("Configuration domain API", XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API),
            AttributesDescriptor("Instance method call", XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD),
            AttributesDescriptor("Table key", XMakeTextAttributes.XMAKE_LUA_TABLE_KEY),
            AttributesDescriptor("Table field", XMakeTextAttributes.XMAKE_LUA_TABLE_FIELD),
            AttributesDescriptor("Local variable", XMakeTextAttributes.XMAKE_LUA_LOCAL_VARIABLE),
            AttributesDescriptor("Parameter", XMakeTextAttributes.XMAKE_LUA_PARAMETER),
            AttributesDescriptor("Label", XMakeTextAttributes.XMAKE_LUA_LABEL),
        )
    }
}
