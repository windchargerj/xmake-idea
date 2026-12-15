package io.xmake.lang.xmake.analysis.query

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.classification.identifier.StructuralIdentifierClassification
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind

class IdentifierSemanticQueryTest : XMakeTestCase() {

    fun testAValidIdentifierKeepsItsClassificationAndReportsNothing() {
        val identifier = identifierAtCaret("tar<caret>get(\"demo\")")

        val view = requireNotNull(IdentifierSemanticQuery.view(identifier))

        assertTrue(view.diagnostics.isEmpty())
        assertEquals(
            StructuralIdentifierClassification.CONFIGURATION_DOMAIN_ENTRY,
            view.classification,
        )
    }

    fun testAnUnresolvedIdentifierReportsOneDiagnosticAndLosesItsClassification() {
        val identifier = identifierAtCaret("missing_<caret>api()")

        val view = requireNotNull(IdentifierSemanticQuery.view(identifier))

        assertEquals(XMakeDiagnosticKind.UNRESOLVED_FUNCTION, view.diagnostics.single().kind)
        assertEquals(null, view.classification)
    }
}
