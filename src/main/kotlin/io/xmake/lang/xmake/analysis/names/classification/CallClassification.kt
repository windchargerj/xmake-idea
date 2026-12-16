package io.xmake.lang.xmake.analysis.names.classification


internal enum class CallSource {
    STABLE_PSI,
    EDITOR_RECOVERY
}

internal data class CallClassification(
    val kind: IdentifierKind,
    val source: CallSource = CallSource.STABLE_PSI
) {
    val isFromStablePsi: Boolean
        get() = source == CallSource.STABLE_PSI
}
