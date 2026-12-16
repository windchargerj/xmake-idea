package io.xmake.lang.xmake.analysis.names.classification

internal enum class ScopeCallKind : IdentifierKind {
    CONFIGURATION_DOMAIN_ENTRY,
    CONFIGURATION_DOMAIN_END,
    NAMESPACE_ENTRY,
    NAMESPACE_END,
    ;

    override val isReferenceCandidate: Boolean = true
}
