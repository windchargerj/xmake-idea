package io.xmake.lang.xmake.analysis.query

import io.xmake.lang.lua.analysis.validation.IdentifierValidationIssue
import io.xmake.lang.lua.analysis.validation.IdentifierValidationSeverity
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierResolutionStatus
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnostic
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticSeverity
import io.xmake.lang.xmake.analysis.facts.IdentifierFactSnapshot
import io.xmake.lang.xmake.analysis.location.toRequiredSemanticLocation

internal object IdentifierDiagnosticProjection {

    /** One identifier reports at most one semantic error. A validation issue is the specific
     *  diagnosis; an unresolved name is the fallback when no rule matched. */
    fun diagnostics(
        element: LuaIdentifier,
        analysis: IdentifierFactSnapshot,
        validationIssue: IdentifierValidationIssue?
    ): List<XMakeDiagnostic> {
        validationIssue?.toDiagnostic(element)?.let { return listOf(it) }
        return listOfNotNull(analysis.unresolvedDiagnostic(element))
    }

    private fun IdentifierValidationIssue.toDiagnostic(fallbackElement: LuaIdentifier): XMakeDiagnostic {
        val locationElement = errorElement
            ?.takeIf { error ->
                error.isValid &&
                    error.project === fallbackElement.project &&
                    error.containingFile?.let { file ->
                        file.isValid && file.project === fallbackElement.project
                    } == true
            }
            ?: fallbackElement
        return XMakeDiagnostic(
            location = locationElement.toRequiredSemanticLocation(),
            message = message,
            severity = severity.toDiagnosticSeverity(),
            kind = severity.toDiagnosticKind()
        )
    }

    private fun IdentifierFactSnapshot.unresolvedDiagnostic(element: LuaIdentifier): XMakeDiagnostic? {
        val name = element.name
        val (kind, message) = when (resolutionStatus) {
            IdentifierResolutionStatus.UNRESOLVED_VARIABLE ->
                XMakeDiagnosticKind.UNRESOLVED_VARIABLE to "Unresolved variable '$name'"

            IdentifierResolutionStatus.UNRESOLVED_FUNCTION ->
                XMakeDiagnosticKind.UNRESOLVED_FUNCTION to "Unresolved function '$name'"

            IdentifierResolutionStatus.RESOLVED -> return null
        }
        return XMakeDiagnostic(
            location = element.toRequiredSemanticLocation(),
            message = message,
            severity = XMakeDiagnosticSeverity.ERROR,
            kind = kind
        )
    }

    private fun IdentifierValidationSeverity.toDiagnosticSeverity(): XMakeDiagnosticSeverity =
        when (this) {
            IdentifierValidationSeverity.ERROR -> XMakeDiagnosticSeverity.ERROR
            IdentifierValidationSeverity.WARNING -> XMakeDiagnosticSeverity.WARNING
        }

    /** Today deprecation is the only warning-severity validation issue; the mapping lives
     *  here so a second warning kind extends this one place. */
    private fun IdentifierValidationSeverity.toDiagnosticKind(): XMakeDiagnosticKind =
        when (this) {
            IdentifierValidationSeverity.ERROR -> XMakeDiagnosticKind.VALIDATION_ERROR
            IdentifierValidationSeverity.WARNING -> XMakeDiagnosticKind.DEPRECATION
        }
}
