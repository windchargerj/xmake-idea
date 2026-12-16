package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.lookup.DomainRegion
import io.xmake.lang.xmake.analysis.lookup.DomainRoot
import io.xmake.lang.xmake.analysis.lookup.DomainState
import io.xmake.lang.xmake.analysis.lookup.ExecutionScope
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.TextSpan

/**
 * Offset index for the whole file. [regionsAt] returns enclosing ranges from inner to outer.
 * [stateAt] selects one execution region and adds the issues at the requested offset.
 */
data class FileScope(
    val fileIdentity: FileIdentity,
    val regions: List<DomainRegion>,
    val scriptSearchRootRanges: List<TextSpan> = emptyList(),
    val issues: List<DescriptionScopeIssue> = emptyList()
) {
    private val fileEndOffset: Int = regions.fileEndOffset()

    fun regionsAt(offset: Int): List<DomainRegion> =
        DomainRegionSelection.regionsAt(regions, offset, fileEndOffset)

    fun enclosingRegion(offset: Int, predicate: (DomainRegion) -> Boolean): DomainRegion? =
        regionsAt(offset).firstOrNull(predicate)

    internal fun enclosingConfigurationRegion(offset: Int): DomainRegion? =
        enclosingRegion(offset) { it.domain == DomainKind.CONFIGURATION }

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
                lookupView = ApiLookupView.Direct(ExecutionScope.Description(DomainRoot.Unknown)),
                evidenceSource = DomainEvidenceSource.PARSED
            )

    fun stateAt(offset: Int): DomainState =
        regionAt(offset).stateAt(fileIdentity, offset, issuesAt(offset))

    fun issuesAt(offset: Int): List<DescriptionScopeIssue> =
        issues.filter { it.location?.rangeSpan?.contains(offset) == true }
}

internal fun List<DomainRegion>.fileEndOffset(): Int = maxOfOrNull { it.rangeEndOffset ?: 0 } ?: 0
