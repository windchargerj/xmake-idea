package io.xmake.lang.xmake.analysis.names.classification

internal sealed interface IdentifierKind {
    val isReferenceCandidate: Boolean
}
