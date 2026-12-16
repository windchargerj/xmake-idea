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
    override fun getDisplayName(): String = XMakeLanguage.displayName
    override fun getIcon(): Icon = XMakeIcons.XMAKE
    override fun getHighlighter(): SyntaxHighlighter = LuaSyntaxHighlighter(XMakeLanguage.INSTANCE)

    override fun getAttributeDescriptors(): Array<AttributesDescriptor> = descriptors
    override fun getColorDescriptors(): Array<ColorDescriptor> = ColorDescriptor.EMPTY_ARRAY
    override fun getAdditionalHighlightingTagToDescriptorMap(): Map<String, TextAttributesKey> = previewTags

    override fun getDemoText(): String = """
        local function <functionDecl>source_path</functionDecl>(<parameter>name</parameter>)
            return "src/" .. <parameter>name</parameter> .. ".c"
        end

        <configurationDomain>target</configurationDomain>("hello")
            <descriptionApi>set_kind</descriptionApi>("binary")

            for _, <localVar>name</localVar> in <descriptionBuiltinFunction>ipairs</descriptionBuiltinFunction>({"main", "greet", "test"}) do
                if <localVar>name</localVar> == "test" then goto <label>next_file</label> end
                <descriptionApi>add_files</descriptionApi>(<luaFunction>source_path</luaFunction>(<localVar>name</localVar>))
                ::<label>next_file</label>::
            end

            <descriptionApi>after_build</descriptionApi>(function (<parameter>target</parameter>)
                <scriptBuiltinFunction>import</scriptBuiltinFunction>("core.base.json", {<tableKey>inherit</tableKey> = true})
                local <localVar>report</localVar> = {
                    <tableKey>name</tableKey> = <parameter>target</parameter>:<instanceMethod>name</instanceMethod>(),
                    <tableKey>version</tableKey> = 1
                }
                if not report.<tableField>name</tableField> then
                    <scriptBuiltinFunction>raise</scriptBuiltinFunction>("Missing target name")
                end
                <scriptBuiltinFunction>print</scriptBuiltinFunction>(<scriptApi>encode</scriptApi>(<localVar>report</localVar>))
            end)
        <configurationDomain>target_end</configurationDomain>()

        -- An unterminated string is a bad token
        local unfinished = "src/*.c
    """.trimIndent()

    private val semanticColors = with(XMakeTextAttributes) {
        mapOf(
            "luaFunction" to AttributesDescriptor("Lua function call", XMAKE_LUA_FUNCTION_CALL),
            "descriptionBuiltinFunction" to AttributesDescriptor(
                "Description builtin function call", XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL
            ),
            "scriptBuiltinFunction" to AttributesDescriptor(
                "Script builtin function call", XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL
            ),
            "descriptionApi" to AttributesDescriptor("Description domain API call", XMAKE_LUA_DESCRIPTION_API_CALL),
            "scriptApi" to AttributesDescriptor("Script domain API call", XMAKE_LUA_SCRIPT_API_CALL),
            "functionDecl" to AttributesDescriptor("Function declaration", XMAKE_LUA_FUNCTION_DECLARATION),
            "configurationDomain" to AttributesDescriptor("Configuration domain API", XMAKE_LUA_CONFIGURATION_DOMAIN_API),
            "instanceMethod" to AttributesDescriptor("Instance method call", XMAKE_LUA_INSTANCE_METHOD),
            "tableKey" to AttributesDescriptor("Table key", XMAKE_LUA_TABLE_KEY),
            "tableField" to AttributesDescriptor("Table field", XMAKE_LUA_TABLE_FIELD),
            "localVar" to AttributesDescriptor("Local variable", XMAKE_LUA_LOCAL_VARIABLE),
            "parameter" to AttributesDescriptor("Parameter", XMAKE_LUA_PARAMETER),
            "label" to AttributesDescriptor("Label", XMAKE_LUA_LABEL),
        )
    }

    private val previewTags = semanticColors.mapValues { (_, descriptor) -> descriptor.key }

    private val descriptors = with(LuaTextAttributes) {
        arrayOf(
            AttributesDescriptor("Keyword", KEYWORD),
            AttributesDescriptor("String", STRING),
            AttributesDescriptor("Number", NUMBER),
            AttributesDescriptor("Comment", COMMENT),
            AttributesDescriptor("Identifier", IDENTIFIER),
            AttributesDescriptor("Operation sign", OPERATION_SIGN),
            AttributesDescriptor("Brackets", BRACKETS),
            AttributesDescriptor("Parentheses", PARENTHESES),
            AttributesDescriptor("Comma", COMMA),
            AttributesDescriptor("Dot", DOT),
            AttributesDescriptor("Bad token", BAD_TOKEN),
        ) + semanticColors.values
    }
}
