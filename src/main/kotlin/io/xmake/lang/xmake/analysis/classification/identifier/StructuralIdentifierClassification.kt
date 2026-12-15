package io.xmake.lang.xmake.analysis.classification.identifier

internal enum class StructuralIdentifierClassification : IdentifierClassificationKind {
    CONFIGURATION_DOMAIN_ENTRY,
    CONFIGURATION_DOMAIN_END,
    NAMESPACE_ENTRY,
    NAMESPACE_END,
    ;

    override val isReferenceCandidate: Boolean = true
}
