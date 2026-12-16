package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.DomainState
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation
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
    private val fileEndOffset: Int = regions.maxOfOrNull { it.rangeEndOffset ?: 0 } ?: 0

    fun regionsAt(offset: Int): List<DomainRegion> =
        DomainRegionSelection.regionsAt(regions, offset, fileEndOffset)

    /** Stop at the first description or configuration, including one with alternative roots.
     *  Never look through a namespace to a configuration that it saved. */
    internal fun enclosingDescriptionRegion(offset: Int): DomainRegion? =
        regionsAt(offset).firstOrNull { !it.lookupView.allScopes { scope -> scope.isScript } }

    /** A single enclosing configuration requires agreement on both kind and namespace. */
    internal fun enclosingConfigurationRegion(offset: Int): DomainRegion? {
        val region = enclosingDescriptionRegion(offset) ?: return null
        val scope = region.lookupView.possibleScopes.distinct().singleOrNull() ?: return null
        return region.takeIf { scope.configurationScopeKind != null && scope.root != DomainRoot.Unknown }
    }

    fun scriptSearchRootRangeAt(offset: Int): TextSpan? =
        scriptSearchRootRanges
            .asSequence()
            .filter { it.containsAt(offset, fileEndOffset) }
            .minWithOrNull(compareBy<TextSpan> { it.length }.thenByDescending { it.startOffset })

    fun regionAt(offset: Int): DomainRegion =
        DomainRegionSelection.innermostAt(regions, offset, fileEndOffset)
            ?: DomainRegion(
                location = null,
                lookupView = ApiLookupView.Direct(ExecutionScope.Description(DomainRoot.Unknown)),
                evidenceSource = DomainEvidenceSource.PARSED
            )

    fun stateAt(offset: Int): DomainState {
        val region = regionAt(offset)
        val location = SemanticLocation(
            fileIdentity = fileIdentity,
            offset = offset,
            rangeStartOffset = region.rangeStartOffset ?: offset,
            rangeEndOffset = region.rangeEndOffset ?: offset,
        )
        return DomainState(location, region, issuesAt(offset))
    }

    fun issuesAt(offset: Int): List<DescriptionScopeIssue> =
        issues.filter { it.location?.rangeSpan?.contains(offset) == true }
}

/** Use the same precedence for editor queries and local function call sites. */
internal object DomainRegionSelection {
    fun regionsAt(regions: List<DomainRegion>, offset: Int, fileEndOffset: Int): List<DomainRegion> =
        containing(regions, offset, fileEndOffset).sortedWith(regionOrder).toList()

    fun innermostAt(regions: List<DomainRegion>, offset: Int, fileEndOffset: Int): DomainRegion? =
        containing(regions, offset, fileEndOffset).minWithOrNull(regionOrder)

    private fun containing(regions: List<DomainRegion>, offset: Int, fileEndOffset: Int) =
        regions.asSequence().filter { it.location?.rangeSpan?.containsAt(offset, fileEndOffset) == true }

    private val regionOrder = compareBy<DomainRegion>(
        { it.location?.rangeSpan?.length ?: Int.MAX_VALUE },
        { it.domain.scopePriority },
        { region ->
            when (region.root) {
                is DomainRoot.Namespace -> 0
                DomainRoot.Global -> 1
                DomainRoot.Unknown -> 2
            }
        }
    )
}

internal val DomainKind.scopePriority: Int
    get() = when (this) {
        DomainKind.SCRIPT -> 0
        DomainKind.CONFIGURATION -> 1
        DomainKind.DESCRIPTION -> 2
        DomainKind.UNKNOWN -> 3
    }
