package io.xmake.lang.xmake.analysis.classification.identifier

internal sealed interface IdentifierClassificationKind {
    val isReferenceCandidate: Boolean

    companion object {
        val entries: Set<IdentifierClassificationKind> =
            linkedSetOf<IdentifierClassificationKind>().apply {
                addAll(LuaHostIdentifierClassification.entries)
                addAll(XMakeOverlayIdentifierClassification.entries)
                addAll(StructuralIdentifierClassification.entries)
            }
    }
}
