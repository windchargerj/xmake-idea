package io.xmake.lang.xmake.analysis.classification.identifier

import junit.framework.TestCase

class IdentifierClassificationKindsTest : TestCase() {

    fun testEntriesPreserveHostOverlayStructuralEncounterOrder() {
        assertEquals(
            LuaHostIdentifierClassification.entries.toList() +
                XMakeOverlayIdentifierClassification.entries.toList() +
                StructuralIdentifierClassification.entries.toList(),
            IdentifierClassificationKind.entries.toList()
        )
    }

    fun testReferenceCandidateFlagsRemainClassificationSpecific() {
        assertTrue(LuaHostIdentifierClassification.FUNCTION_CALL.isReferenceCandidate)
        assertFalse(LuaHostIdentifierClassification.LOCAL_VARIABLE.isReferenceCandidate)
        assertTrue(XMakeOverlayIdentifierClassification.FUNCTION_CALL.isReferenceCandidate)
        assertTrue(StructuralIdentifierClassification.NAMESPACE_ENTRY.isReferenceCandidate)
    }
}
