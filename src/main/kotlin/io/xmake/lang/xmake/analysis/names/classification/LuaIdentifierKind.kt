package io.xmake.lang.xmake.analysis.names.classification

internal enum class LuaIdentifierKind(
    override val isReferenceCandidate: Boolean = true
) : IdentifierKind {
    FUNCTION_DECLARATION,
    FUNCTION_CALL,
    TABLE_KEY(
        isReferenceCandidate = false
    ),
    TABLE_FIELD(
        isReferenceCandidate = false
    ),
    LOCAL_VARIABLE(
        isReferenceCandidate = false
    ),
    PARAMETER(
        isReferenceCandidate = false
    ),
    LABEL(
        isReferenceCandidate = false
    ),
}
