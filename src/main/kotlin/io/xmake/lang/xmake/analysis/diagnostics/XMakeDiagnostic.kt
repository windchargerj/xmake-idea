package io.xmake.lang.xmake.analysis.diagnostics

import io.xmake.lang.xmake.language.source.SemanticLocation

/** A problem reported by the IDE analysis of an Xmake script. */
data class XMakeDiagnostic(
    val location: SemanticLocation,
    val message: String,
    val severity: XMakeDiagnosticSeverity,
    val kind: XMakeDiagnosticKind
) {
    init {
        require(message.isNotBlank()) { "message must not be blank" }
    }
}

enum class XMakeDiagnosticSeverity {
    WARNING,
    ERROR
}

enum class XMakeDiagnosticKind {
    /** Includes known APIs outside their scope and unknown scope-table keys. */
    VALIDATION_ERROR,
    UNRESOLVED_VARIABLE,
    UNRESOLVED_FUNCTION,
    DEPRECATION;

    /** The editor highlights scope errors and missing names alike. */
    val isUnresolvedFamily: Boolean
        get() = when (this) {
            VALIDATION_ERROR, UNRESOLVED_VARIABLE, UNRESOLVED_FUNCTION -> true
            DEPRECATION -> false
        }
}
