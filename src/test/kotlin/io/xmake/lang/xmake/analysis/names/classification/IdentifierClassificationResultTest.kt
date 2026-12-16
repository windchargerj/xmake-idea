package io.xmake.lang.xmake.analysis.names.classification

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.identifiers.IdentifierFacts
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery

class IdentifierClassificationResultTest : XMakeTestCase() {

    fun testAnUnresolvedCallGainsAClassificationOnlyWhenTheFunctionIsBound() {
        val missing = IdentifierFacts.forElement(identifierAtCaret("gre<caret>et()"))
        assertEquals(NameResolutionIssue.UNRESOLVED_FUNCTION, missing.nameIssue)
        assertNull(missing.classificationKind)
        assertNull(missing.call)

        val bound = IdentifierFacts.forElement(identifierAtCaret("local function greet() end\ngre<caret>et()"))
        assertNull(bound.nameIssue)
        assertEquals(LuaIdentifierKind.FUNCTION_CALL, bound.classificationKind)
        assertTrue(requireNotNull(bound.call).isFromStablePsi)
    }

    fun testRecoveredCallIsNeitherAnUnresolvedNameNorAStableReference() {
        val head = identifierAtCaret("local function greet() end\ngre<caret>et")
        val facts = IdentifierFacts.forElement(head)
        assertFalse(requireNotNull(facts.call).isFromStablePsi)
        assertNull(facts.classificationKind)
        assertNull(facts.nameIssue)
        assertFalse(IdentifierReferenceQuery.isReferenceCandidate(head))
    }
}
