package io.xmake.lang.xmake.analysis.names.classification

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.identifiers.IdentifierFacts
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery

class IdentifierClassificationResultTest : XMakeTestCase() {

    fun testAnUnresolvedCallGainsAClassificationOnlyWhenTheFunctionIsBound() {
        val use = identifierAtCaret("gre<caret>et()")
        val missing = IdentifierFacts.forElement(use)
        assertEquals(NameResolutionIssue.UNRESOLVED_FUNCTION, missing.nameIssue)
        assertNull(missing.kind)
        assertTrue(IdentifierReferenceQuery.isReferenceCandidate(use))

        val bound = IdentifierFacts.forElement(identifierAtCaret("local function greet() end\ngre<caret>et()"))
        assertNull(bound.nameIssue)
        assertEquals(LuaIdentifierKind.FUNCTION_CALL, bound.kind)
    }

    fun testRecoveredCallIsNeitherAnUnresolvedNameNorAStableReference() {
        val head = identifierAtCaret("local function greet() end\ngre<caret>et")
        val facts = IdentifierFacts.forElement(head)
        assertNull(facts.kind)
        assertNull(facts.nameIssue)
        assertFalse(IdentifierReferenceQuery.isReferenceCandidate(head))
    }
}
