package io.xmake.lang.xmake.analysis.names.classification

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.identifiers.IdentifierFacts

class IdentifierKindsTest : XMakeTestCase() {

    fun testLocalFunctionShadowsNamespaceEntry() {
        assertEquals(ScopeCallKind.NAMESPACE_ENTRY, kindAtCaret("""name<caret>space("demo")"""))
        assertEquals(
            LuaIdentifierKind.FUNCTION_CALL,
            kindAtCaret(
                """
                local function namespace(name) end
                name<caret>space("demo")
                """
            )
        )
    }

    fun testTargetHookIsADescriptionApiCall() {
        assertEquals(
            XMakeCallKind.DESCRIPTION_API_CALL,
            kindAtCaret(
                """
                target("demo")
                    on_lo<caret>ad(function (t) end)
                target_end()
                """
            )
        )
    }

    fun testReferenceCandidateFlagsRemainClassificationSpecific() {
        assertTrue(LuaIdentifierKind.FUNCTION_CALL.isReferenceCandidate)
        assertFalse(LuaIdentifierKind.LOCAL_VARIABLE.isReferenceCandidate)
        assertTrue(XMakeCallKind.FUNCTION_CALL.isReferenceCandidate)
        assertTrue(ScopeCallKind.NAMESPACE_ENTRY.isReferenceCandidate)
    }

    private fun kindAtCaret(source: String): IdentifierKind? =
        IdentifierFacts.forElement(identifierAtCaret(source.trimIndent())).classificationKind
}
