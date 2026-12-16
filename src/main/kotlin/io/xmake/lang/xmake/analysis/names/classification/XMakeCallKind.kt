package io.xmake.lang.xmake.analysis.names.classification

internal enum class XMakeCallKind(
    override val isReferenceCandidate: Boolean = true
) : IdentifierKind {
    FUNCTION_CALL,
    DESCRIPTION_BUILTIN_FUNCTION_CALL,
    SCRIPT_BUILTIN_FUNCTION_CALL,
    DESCRIPTION_API_CALL,
    SCRIPT_API_CALL,
    MODULE_CALL,
    INSTANCE_METHOD,
}
