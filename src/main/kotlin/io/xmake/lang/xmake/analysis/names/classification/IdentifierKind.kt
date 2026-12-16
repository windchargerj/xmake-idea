package io.xmake.lang.xmake.analysis.names.classification

/** A name can have a role, a call classification or a reportable lookup failure. */
internal sealed interface IdentifierClassification

internal sealed interface IdentifierKind : IdentifierClassification {
    val isReferenceCandidate: Boolean
}

internal enum class LuaIdentifierKind(override val isReferenceCandidate: Boolean) : IdentifierKind {
    FUNCTION_DECLARATION(true),
    FUNCTION_CALL(true),
    TABLE_KEY(false),
    TABLE_FIELD(false),
    LOCAL_VARIABLE(false),
    PARAMETER(false),
    LABEL(false),
}

internal enum class NameResolutionIssue : IdentifierClassification {
    UNRESOLVED_VARIABLE,
    UNRESOLVED_FUNCTION,
}
