package io.xmake.lang.xmake.ide.highlighting

import com.intellij.openapi.editor.colors.TextAttributesKey
import io.xmake.lang.xmake.analysis.names.classification.IdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.LuaIdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.ScopeCallKind
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind

internal object IdentifierHighlightTextAttributes {

    fun get(classification: IdentifierKind): TextAttributesKey = when (classification) {
        LuaIdentifierKind.FUNCTION_DECLARATION -> XMakeTextAttributes.XMAKE_LUA_FUNCTION_DECLARATION
        LuaIdentifierKind.FUNCTION_CALL,
        XMakeCallKind.FUNCTION_CALL,
        XMakeCallKind.MODULE_CALL -> XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL
        LuaIdentifierKind.TABLE_KEY -> XMakeTextAttributes.XMAKE_LUA_TABLE_KEY
        LuaIdentifierKind.TABLE_FIELD -> XMakeTextAttributes.XMAKE_LUA_TABLE_FIELD
        LuaIdentifierKind.LOCAL_VARIABLE -> XMakeTextAttributes.XMAKE_LUA_LOCAL_VARIABLE
        LuaIdentifierKind.PARAMETER -> XMakeTextAttributes.XMAKE_LUA_PARAMETER
        LuaIdentifierKind.LABEL -> XMakeTextAttributes.XMAKE_LUA_LABEL
        XMakeCallKind.DESCRIPTION_BUILTIN_FUNCTION_CALL ->
            XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL
        XMakeCallKind.SCRIPT_BUILTIN_FUNCTION_CALL ->
            XMakeTextAttributes.XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL
        XMakeCallKind.DESCRIPTION_API_CALL -> XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL
        XMakeCallKind.SCRIPT_API_CALL -> XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL
        XMakeCallKind.INSTANCE_METHOD -> XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD
        ScopeCallKind.CONFIGURATION_DOMAIN_ENTRY,
        ScopeCallKind.CONFIGURATION_DOMAIN_END,
        ScopeCallKind.NAMESPACE_ENTRY,
        ScopeCallKind.NAMESPACE_END -> XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API
    }
}
