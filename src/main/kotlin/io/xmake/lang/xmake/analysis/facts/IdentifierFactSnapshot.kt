package io.xmake.lang.xmake.analysis.facts

import io.xmake.lang.xmake.analysis.classification.call.CallAnalysis
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierClassificationKind
import io.xmake.lang.xmake.analysis.classification.identifier.IdentifierResolutionStatus

internal data class IdentifierFactSnapshot(
    val classificationKind: IdentifierClassificationKind?,
    val resolutionStatus: IdentifierResolutionStatus,
    val callableInfo: CallAnalysis?
)
