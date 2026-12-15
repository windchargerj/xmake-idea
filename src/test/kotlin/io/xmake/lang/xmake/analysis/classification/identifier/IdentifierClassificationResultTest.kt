package io.xmake.lang.xmake.analysis.classification.identifier

import junit.framework.TestCase

class IdentifierClassificationResultTest : TestCase() {

    fun testRejectsUnresolvedClassificationKind() {
        try {
            IdentifierClassificationResult(
                classificationKind = LuaHostIdentifierClassification.FUNCTION_CALL,
                resolutionStatus = IdentifierResolutionStatus.UNRESOLVED_FUNCTION
            )
            fail("Expected IdentifierClassificationResult to reject classificationKind for unresolved status")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("classificationKind to be null"))
            assertTrue(error.message.orEmpty().contains("UNRESOLVED_FUNCTION"))
        }
    }
}
