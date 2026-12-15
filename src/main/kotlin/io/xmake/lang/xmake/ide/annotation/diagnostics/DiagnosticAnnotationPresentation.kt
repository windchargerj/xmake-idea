package io.xmake.lang.xmake.ide.annotation.diagnostics

import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.util.TextRange
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnostic
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticSeverity
import io.xmake.lang.xmake.analysis.location.semanticFileIdentityOrNull
import io.xmake.lang.xmake.language.source.SemanticLocation

internal object DiagnosticAnnotationPresentation {

    fun severity(diagnostic: XMakeDiagnostic): HighlightSeverity =
        when (diagnostic.severity) {
            XMakeDiagnosticSeverity.WARNING -> HighlightSeverity.WARNING
            XMakeDiagnosticSeverity.ERROR -> HighlightSeverity.ERROR
        }

    /** Kotlin-style presentation, decided by diagnostic kind first and severity only as the
     *  fallback -- the shape of `KotlinDiagnosticHighlightVisitor.getHighlightInfoType`.
     *  The unresolved family (xmake's `unknown interface` / `unknown key`) paints red text
     *  through the platform's unknown-symbol style; anything else takes the severity's own
     *  decoration, so a future structural error kind keeps the red wave instead of silently
     *  turning red. */
    fun highlightType(diagnostic: XMakeDiagnostic): ProblemHighlightType =
        if (diagnostic.kind.isUnresolvedFamily) {
            ProblemHighlightType.LIKE_UNKNOWN_SYMBOL
        } else if (diagnostic.kind == XMakeDiagnosticKind.DEPRECATION) {
            ProblemHighlightType.LIKE_DEPRECATED
        } else {
            when (diagnostic.severity) {
                XMakeDiagnosticSeverity.ERROR -> ProblemHighlightType.GENERIC_ERROR
                XMakeDiagnosticSeverity.WARNING -> ProblemHighlightType.GENERIC_ERROR_OR_WARNING
            }
        }

    fun range(diagnostic: XMakeDiagnostic, element: LuaIdentifier): TextRange? {
        val location = diagnostic.location
        val currentFileIdentity = element.semanticFileIdentityOrNull() ?: return null
        if (location.fileIdentity.value != currentFileIdentity) {
            return null
        }
        return location.toTextRange(element)
    }

    private fun SemanticLocation.toTextRange(element: LuaIdentifier): TextRange? {
        val elementRange = element.textRange
        val fileRange = element.containingFile?.textRange ?: return elementRange
        val start = rangeStartOffset ?: return elementRange
        val end = rangeEndOffset ?: return elementRange

        if (start !in 0 until end) {
            return elementRange
        }
        if (offset !in start until end) {
            return elementRange
        }
        val diagnosticRange = TextRange(start, end)
        if (!fileRange.containsDiagnosticRange(diagnosticRange)) {
            return elementRange
        }

        return diagnosticRange.takeIf { elementRange.containsDiagnosticRange(it) }
    }

    private fun TextRange.containsDiagnosticRange(range: TextRange): Boolean =
        range.startOffset >= startOffset && range.endOffset <= endOffset
}
