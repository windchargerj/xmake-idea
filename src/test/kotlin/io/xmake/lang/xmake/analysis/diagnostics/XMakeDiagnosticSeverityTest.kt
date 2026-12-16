package io.xmake.lang.xmake.analysis.diagnostics

import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.lang.annotation.HighlightSeverity
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.analysis.validation.IdentifierValidationIssue
import io.xmake.lang.lua.analysis.validation.IdentifierValidationSeverity
import io.xmake.lang.xmake.analysis.identifiers.IdentifierDiagnostics
import io.xmake.lang.xmake.analysis.identifiers.IdentifierFacts
import io.xmake.lang.xmake.ide.annotation.diagnostics.DiagnosticAnnotationPresentation

class XMakeDiagnosticSeverityTest : XMakeTestCase() {

    fun testValidationWarningHighlightsDeprecatedUsage() {
        val diagnostic = validationDiagnostic(IdentifierValidationSeverity.WARNING)

        assertEquals(XMakeDiagnosticSeverity.WARNING, diagnostic.severity)
        assertEquals(HighlightSeverity.WARNING, DiagnosticAnnotationPresentation.severity(diagnostic))
        assertEquals(ProblemHighlightType.LIKE_DEPRECATED, DiagnosticAnnotationPresentation.highlightType(diagnostic))
    }

    fun testValidationErrorHighlightsUnknownSymbol() {
        val diagnostic = validationDiagnostic(IdentifierValidationSeverity.ERROR)

        assertEquals(XMakeDiagnosticSeverity.ERROR, diagnostic.severity)
        assertEquals(HighlightSeverity.ERROR, DiagnosticAnnotationPresentation.severity(diagnostic))
        assertEquals(ProblemHighlightType.LIKE_UNKNOWN_SYMBOL, DiagnosticAnnotationPresentation.highlightType(diagnostic))
    }

    private fun validationDiagnostic(severity: IdentifierValidationSeverity): XMakeDiagnostic {
        val identifier = identifierAtCaret("""set_pro<caret>ject("demo")""")
        val issue = IdentifierValidationIssue(
            message = "Invalid API usage",
            availableScopes = emptyList(),
            severity = severity
        )
        return IdentifierDiagnostics.diagnostics(identifier, IdentifierFacts.forElement(identifier), issue).single()
    }
}
