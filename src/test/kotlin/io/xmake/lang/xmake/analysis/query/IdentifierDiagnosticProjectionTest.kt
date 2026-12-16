package io.xmake.lang.xmake.analysis.query

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.analysis.validation.IdentifierValidationIssue
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.classification.identifier.NameResolutionIssue
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticSeverity
import io.xmake.lang.xmake.analysis.facts.IdentifierFacts

class IdentifierDiagnosticProjectionTest : XMakeTestCase() {

    fun testValidationReplacesUnresolvedAndRetainsExplicitErrorElement() {
        val fallback = identifierAtCaret(
            """
            local source = 1
            local copy = miss<caret>ing
            """.trimIndent()
        )
        val errorElement = PsiTreeUtil.findChildrenOfType(
            fallback.containingFile,
            LuaIdentifier::class.java
        ).first { it.name == "source" }
        val diagnostic = IdentifierDiagnosticProjection.diagnostics(
            fallback,
            identifierFacts(
                nameIssue = NameResolutionIssue.UNRESOLVED_VARIABLE
            ),
            IdentifierValidationIssue(
                message = "Invalid source usage",
                availableScopes = emptyList(),
                errorElement = errorElement
            )
        ).single()

        assertEquals(XMakeDiagnosticKind.VALIDATION_ERROR, diagnostic.kind)
        assertEquals(XMakeDiagnosticSeverity.ERROR, diagnostic.severity)
        assertEquals(errorElement.textRange.startOffset, diagnostic.location.rangeStartOffset)
        assertEquals(errorElement.textRange.endOffset, diagnostic.location.rangeEndOffset)
    }

    fun testValidationWithoutErrorElementUsesFallbackLocation() {
        val fallback = identifierAtCaret("local copy = val<caret>ue")
        val diagnostic = IdentifierDiagnosticProjection.diagnostics(
            fallback,
            identifierFacts(),
            IdentifierValidationIssue(
                message = "Invalid value",
                availableScopes = emptyList()
            )
        ).single()

        assertEquals(fallback.textRange.startOffset, diagnostic.location.rangeStartOffset)
        assertEquals(fallback.textRange.endOffset, diagnostic.location.rangeEndOffset)
    }

    fun testInvalidErrorElementUsesFallbackLocation() {
        val invalidErrorElement = identifierAtCaret("local old = sou<caret>rce")
        val fallback = identifierAtCaret("local current = val<caret>ue")
        assertFalse(invalidErrorElement.isValid)

        val diagnostic = IdentifierDiagnosticProjection.diagnostics(
            fallback,
            identifierFacts(),
            IdentifierValidationIssue(
                message = "Invalid stale source",
                availableScopes = emptyList(),
                errorElement = invalidErrorElement
            )
        ).single()

        assertEquals(fallback.textRange.startOffset, diagnostic.location.rangeStartOffset)
        assertEquals(fallback.textRange.endOffset, diagnostic.location.rangeEndOffset)
    }

    fun testResolvedSnapshotWithoutValidationProducesNoDiagnostics() {
        val element = identifierAtCaret(
            """
            local value = 1
            local copy = val<caret>ue
            """.trimIndent()
        )

        assertTrue(IdentifierDiagnosticProjection.diagnostics(element, identifierFacts(), null).isEmpty())
    }

    fun testUnresolvedVariableMapsExactKindAndMessage() {
        val element = identifierAtCaret("local copy = val<caret>ue")
        val diagnostic = IdentifierDiagnosticProjection.diagnostics(
            element,
            identifierFacts(nameIssue = NameResolutionIssue.UNRESOLVED_VARIABLE),
            null
        ).single()

        assertEquals(XMakeDiagnosticKind.UNRESOLVED_VARIABLE, diagnostic.kind)
        assertEquals("Unresolved variable 'value'", diagnostic.message)
    }

    fun testUnresolvedFunctionMapsExactKindAndMessage() {
        val element = identifierAtCaret("set_miss<caret>ing()")
        val diagnostic = IdentifierDiagnosticProjection.diagnostics(
            element,
            identifierFacts(nameIssue = NameResolutionIssue.UNRESOLVED_FUNCTION),
            null
        ).single()

        assertEquals(XMakeDiagnosticKind.UNRESOLVED_FUNCTION, diagnostic.kind)
        assertEquals("Unresolved function 'set_missing'", diagnostic.message)
    }

    private fun identifierFacts(
        nameIssue: NameResolutionIssue? = null
    ): IdentifierFacts =
        IdentifierFacts(
            classificationKind = null,
            nameIssue = nameIssue,
            call = null
        )
}
