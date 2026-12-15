package io.xmake.lang.xmake.analysis.classification.identifier


internal data class IdentifierClassificationResult(
    val classificationKind: IdentifierClassificationKind?,
    val resolutionStatus: IdentifierResolutionStatus
) {
    init {
        check(!resolutionStatus.isUnresolved || classificationKind == null) {
            "IdentifierClassificationResult requires classificationKind to be null when resolutionStatus is unresolved: " +
                "resolutionStatus=$resolutionStatus, classificationKind=$classificationKind"
        }
    }

    companion object {
        fun luaHost(kind: LuaHostIdentifierClassification): IdentifierClassificationResult =
            IdentifierClassificationResult(
                classificationKind = kind,
                resolutionStatus = IdentifierResolutionStatus.RESOLVED
            )

        fun unresolved(status: IdentifierResolutionStatus): IdentifierClassificationResult {
            require(status.isUnresolved) { "Expected unresolved status but got $status" }
            return IdentifierClassificationResult(
                classificationKind = null,
                resolutionStatus = status
            )
        }

        fun neutral(): IdentifierClassificationResult =
            IdentifierClassificationResult(
                classificationKind = null,
                resolutionStatus = IdentifierResolutionStatus.RESOLVED
            )
    }
}
