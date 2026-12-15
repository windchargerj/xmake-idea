package io.xmake.lang.xmake.ide.highlighting

import com.intellij.openapi.editor.colors.TextAttributesKey
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierClassificationKind
import io.xmake.lang.xmake.analysis.classification.identifier.LuaHostIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.StructuralIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification

internal object IdentifierHighlightTextAttributes {

    fun get(classification: IdentifierClassificationKind): TextAttributesKey = when (classification) {
        LuaHostIdentifierClassification.FUNCTION_DECLARATION -> XMakeTextAttributes.XMAKE_LUA_FUNCTION_DECLARATION
        LuaHostIdentifierClassification.FUNCTION_CALL -> XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL
        LuaHostIdentifierClassification.TABLE_KEY -> XMakeTextAttributes.XMAKE_LUA_TABLE_KEY
        LuaHostIdentifierClassification.TABLE_FIELD -> XMakeTextAttributes.XMAKE_LUA_TABLE_FIELD
        LuaHostIdentifierClassification.LOCAL_VARIABLE -> XMakeTextAttributes.XMAKE_LUA_LOCAL_VARIABLE
        LuaHostIdentifierClassification.PARAMETER -> XMakeTextAttributes.XMAKE_LUA_PARAMETER
        LuaHostIdentifierClassification.LABEL -> XMakeTextAttributes.XMAKE_LUA_LABEL
        XMakeOverlayIdentifierClassification.FUNCTION_CALL -> XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL
        XMakeOverlayIdentifierClassification.DESCRIPTION_BUILTIN_FUNCTION_CALL ->
            XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_BUILTIN_FUNCTION_CALL
        XMakeOverlayIdentifierClassification.SCRIPT_BUILTIN_FUNCTION_CALL ->
            XMakeTextAttributes.XMAKE_LUA_SCRIPT_BUILTIN_FUNCTION_CALL
        XMakeOverlayIdentifierClassification.DESCRIPTION_API_CALL -> XMakeTextAttributes.XMAKE_LUA_DESCRIPTION_API_CALL
        XMakeOverlayIdentifierClassification.SCRIPT_API_CALL -> XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL
        XMakeOverlayIdentifierClassification.MODULE_CALL -> XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL
        XMakeOverlayIdentifierClassification.INSTANCE_METHOD -> XMakeTextAttributes.XMAKE_LUA_INSTANCE_METHOD
        StructuralIdentifierClassification.CONFIGURATION_DOMAIN_ENTRY ->
            XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API
        StructuralIdentifierClassification.CONFIGURATION_DOMAIN_END -> XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API
        StructuralIdentifierClassification.NAMESPACE_ENTRY -> XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API
        StructuralIdentifierClassification.NAMESPACE_END -> XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API
    }
}
