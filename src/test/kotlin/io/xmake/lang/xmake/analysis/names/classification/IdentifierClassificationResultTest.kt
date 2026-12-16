package io.xmake.lang.xmake.analysis.names.classification

import io.xmake.lang.xmake.analysis.identifiers.IdentifierFacts
import junit.framework.TestCase

class IdentifierClassificationResultTest : TestCase() {

    fun testRejectsUnresolvedClassificationKind() {
        try {
            IdentifierFacts(
                classificationKind = LuaIdentifierKind.FUNCTION_CALL,
                nameIssue = NameResolutionIssue.UNRESOLVED_FUNCTION
            )
            fail("Expected IdentifierFacts to reject a classification alongside a name issue")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("classificationKind to be null"))
            assertTrue(error.message.orEmpty().contains("UNRESOLVED_FUNCTION"))
        }
    }
}
