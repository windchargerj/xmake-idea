package io.xmake.lang.xmake.analysis.classification.identifier

internal enum class LuaHostIdentifierClassification(
    override val isReferenceCandidate: Boolean = true
) : IdentifierClassificationKind {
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
