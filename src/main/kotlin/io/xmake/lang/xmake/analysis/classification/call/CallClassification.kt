package io.xmake.lang.xmake.analysis.classification.call

import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierClassificationKind

internal enum class CallSource {
    STABLE_PSI,
    EDITOR_RECOVERY
}

internal data class CallClassification(
    val kind: IdentifierClassificationKind,
    val source: CallSource = CallSource.STABLE_PSI
) {
    val isFromStablePsi: Boolean
        get() = source == CallSource.STABLE_PSI
}
