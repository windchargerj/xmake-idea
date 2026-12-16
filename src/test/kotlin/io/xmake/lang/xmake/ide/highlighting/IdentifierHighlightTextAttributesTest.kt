package io.xmake.lang.xmake.ide.highlighting

import io.xmake.lang.xmake.analysis.names.classification.LuaIdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.ScopeCallKind
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind
import junit.framework.TestCase

class IdentifierHighlightTextAttributesTest : TestCase() {

    fun testClassificationsMapToExpectedKeys() {
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_FUNCTION_DECLARATION,
            IdentifierHighlightTextAttributes.get(LuaIdentifierKind.FUNCTION_DECLARATION)
        )
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_SCRIPT_API_CALL,
            IdentifierHighlightTextAttributes.get(XMakeCallKind.SCRIPT_API_CALL)
        )
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API,
            IdentifierHighlightTextAttributes.get(ScopeCallKind.CONFIGURATION_DOMAIN_ENTRY)
        )
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API,
            IdentifierHighlightTextAttributes.get(ScopeCallKind.NAMESPACE_END)
        )
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_FUNCTION_CALL,
            IdentifierHighlightTextAttributes.get(XMakeCallKind.MODULE_CALL)
        )
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_TABLE_FIELD,
            IdentifierHighlightTextAttributes.get(LuaIdentifierKind.TABLE_FIELD)
        )
        assertEquals(
            XMakeTextAttributes.XMAKE_LUA_LABEL,
            IdentifierHighlightTextAttributes.get(LuaIdentifierKind.LABEL)
        )
    }
}
