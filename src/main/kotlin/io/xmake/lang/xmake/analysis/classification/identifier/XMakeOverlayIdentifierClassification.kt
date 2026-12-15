package io.xmake.lang.xmake.analysis.classification.identifier

internal enum class XMakeOverlayIdentifierClassification(
    override val isReferenceCandidate: Boolean = true
) : IdentifierClassificationKind {
    FUNCTION_CALL,
    DESCRIPTION_BUILTIN_FUNCTION_CALL,
    SCRIPT_BUILTIN_FUNCTION_CALL,
    DESCRIPTION_API_CALL,
    SCRIPT_API_CALL,
    MODULE_CALL,
    INSTANCE_METHOD,
}
