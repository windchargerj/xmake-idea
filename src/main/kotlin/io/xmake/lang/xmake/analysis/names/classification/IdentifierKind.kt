package io.xmake.lang.xmake.analysis.names.classification

internal sealed interface IdentifierKind {
    val isReferenceCandidate: Boolean

    companion object {
        val entries: Set<IdentifierKind> =
            linkedSetOf<IdentifierKind>().apply {
                addAll(LuaIdentifierKind.entries)
                addAll(XMakeCallKind.entries)
                addAll(ScopeCallKind.entries)
            }
    }
}
