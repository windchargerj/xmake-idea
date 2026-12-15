package io.xmake.lang.xmake.analysis.classification.identifier

internal enum class IdentifierResolutionStatus {
    RESOLVED,
    UNRESOLVED_VARIABLE,
    UNRESOLVED_FUNCTION;

    val isUnresolved: Boolean
        get() = this != RESOLVED
}
