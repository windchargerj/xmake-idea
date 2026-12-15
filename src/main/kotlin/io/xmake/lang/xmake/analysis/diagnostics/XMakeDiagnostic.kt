package io.xmake.lang.xmake.analysis.diagnostics

import io.xmake.lang.xmake.language.source.SemanticLocation

/**
 * Unified diagnostic emitted by the xmake.lua DSL overlay for IDE-facing consumers.
 *
 * This is not the official Xmake tool diagnostic model. It is the plugin's stable
 * cross-layer carrier after subsystem issues have been projected into a user-facing
 * problem report with kind, severity, and location.
 */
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
