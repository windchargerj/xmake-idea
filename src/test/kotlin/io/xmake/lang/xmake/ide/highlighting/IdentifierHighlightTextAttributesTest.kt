package io.xmake.lang.xmake.ide.highlighting

import io.xmake.lang.xmake.analysis.classification.identifier.LuaHostIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.StructuralIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification
import junit.framework.TestCase

class IdentifierHighlightTextAttributesTest : TestCase() {

    fun testClassificationsMapToExpectedKeys() {
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_FUNCTION_DECLARATION,
            IdentifierHighlightTextAttributes.get(LuaHostIdentifierClassification.FUNCTION_DECLARATION)
        )
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL,
            IdentifierHighlightTextAttributes.get(XMakeOverlayIdentifierClassification.SCRIPT_API_CALL)
        )
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API,
            IdentifierHighlightTextAttributes.get(StructuralIdentifierClassification.CONFIGURATION_DOMAIN_ENTRY)
        )
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API,
            IdentifierHighlightTextAttributes.get(StructuralIdentifierClassification.NAMESPACE_END)
        )
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL,
            IdentifierHighlightTextAttributes.get(XMakeOverlayIdentifierClassification.MODULE_CALL)
        )
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_TABLE_FIELD,
            IdentifierHighlightTextAttributes.get(LuaHostIdentifierClassification.TABLE_FIELD)
        )
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_LABEL,
            IdentifierHighlightTextAttributes.get(LuaHostIdentifierClassification.LABEL)
        )
    }
}
