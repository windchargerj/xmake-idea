package io.xmake.lang.xmake.analysis.names.classification

import junit.framework.TestCase

class IdentifierKindsTest : TestCase() {

    fun testEntriesPreserveHostOverlayStructuralEncounterOrder() {
        assertEquals(
            LuaIdentifierKind.entries.toList() +
                XMakeCallKind.entries.toList() +
                ScopeCallKind.entries.toList(),
            IdentifierKind.entries.toList()
        )
    }

    fun testReferenceCandidateFlagsRemainClassificationSpecific() {
        assertTrue(LuaIdentifierKind.FUNCTION_CALL.isReferenceCandidate)
        assertFalse(LuaIdentifierKind.LOCAL_VARIABLE.isReferenceCandidate)
        assertTrue(XMakeCallKind.FUNCTION_CALL.isReferenceCandidate)
        assertTrue(ScopeCallKind.NAMESPACE_ENTRY.isReferenceCandidate)
    }
}
