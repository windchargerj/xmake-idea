package io.xmake.lang.xmake.analysis.classification.call

import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierClassificationKind

internal enum class CallAnalysisSource {
    STABLE_PSI,
    EDITOR_RECOVERY
}

internal data class CallAnalysis(
    val kind: IdentifierClassificationKind,
    val source: CallAnalysisSource = CallAnalysisSource.STABLE_PSI
) {
    val isStableFact: Boolean
        get() = source == CallAnalysisSource.STABLE_PSI
}
