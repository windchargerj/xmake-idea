package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation
import io.xmake.lang.xmake.language.source.TextSpan

data class FileScope(
    val fileIdentity: FileIdentity,
    val regions: List<DomainRegion>,
    val scriptSearchRootRanges: List<TextSpan> = emptyList(),
    val issues: List<DescriptionScopeIssue> = emptyList()
) {
    private val fileEndOffset: Int = regions.maxOfOrNull { it.rangeEndOffset ?: 0 } ?: 0

    fun regionsAt(offset: Int): List<DomainRegion> =
        DomainRegionSelection.regionsAt(regions, offset, fileEndOffset)

    fun enclosingRegion(offset: Int, predicate: (DomainRegion) -> Boolean): DomainRegion? =
        regionsAt(offset).firstOrNull(predicate)

    fun scriptSearchRootRangeAt(offset: Int): TextSpan? =
        scriptSearchRootRanges
            .asSequence()
            .filter { it.containsAt(offset, fileEndOffset) }
            .minWithOrNull(compareBy<TextSpan> { it.length }.thenByDescending { it.startOffset })

    fun regionAt(offset: Int): DomainRegion =
        regionsAt(offset).firstOrNull()
            ?: DomainRegion(
                id = "${fileIdentity.value}:$offset:$offset",
                location = null,
                domain = DomainKind.DESCRIPTION,
                root = DomainRoot.Unknown,
                evidenceSource = DomainEvidenceSource.PARSED
            )

    fun stateAt(offset: Int): DomainState {
        val region = regionAt(offset)
        return DomainState(
            location = SemanticLocation(
                fileIdentity = fileIdentity,
                offset = offset,
                rangeStartOffset = region.rangeStartOffset ?: offset,
                rangeEndOffset = region.rangeEndOffset ?: offset
            ),
            domain = region.domain,
            configurationType = region.configurationType,
            root = region.root,
            region = region,
            evidenceSource = region.evidenceSource,
            issues = issuesAt(offset),
            callingScopes = region.callingScopes,
            callersUnknown = region.callersUnknown
        )
    }

    fun issuesAt(offset: Int): List<DescriptionScopeIssue> =
        issues.filter { it.location?.rangeSpan?.contains(offset) == true }
}
