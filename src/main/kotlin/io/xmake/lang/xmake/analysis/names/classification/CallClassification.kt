package io.xmake.lang.xmake.analysis.names.classification

internal enum class CallSource {
    STABLE_PSI,
    EDITOR_RECOVERY
}

internal data class CallClassification(
    val kind: IdentifierKind,
    val source: CallSource = CallSource.STABLE_PSI
) : IdentifierClassification {
    val isFromStablePsi: Boolean
        get() = source == CallSource.STABLE_PSI
}

internal enum class ScopeCallKind : IdentifierKind {
    CONFIGURATION_DOMAIN_ENTRY,
    CONFIGURATION_DOMAIN_END,
    NAMESPACE_ENTRY,
    NAMESPACE_END;

    override val isReferenceCandidate: Boolean get() = true
}

internal enum class XMakeCallKind : IdentifierKind {
    FUNCTION_CALL,
    DESCRIPTION_BUILTIN_FUNCTION_CALL,
    SCRIPT_BUILTIN_FUNCTION_CALL,
    DESCRIPTION_API_CALL,
    SCRIPT_API_CALL,
    MODULE_CALL,
    INSTANCE_METHOD;

    override val isReferenceCandidate: Boolean get() = true
}
