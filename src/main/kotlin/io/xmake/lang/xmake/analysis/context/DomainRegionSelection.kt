package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.analysis.lookup.DomainRegion
import io.xmake.lang.xmake.analysis.lookup.DomainRoot

import io.xmake.lang.xmake.catalog.api.DomainKind

object DomainRegionSelection {
    fun regionsAt(regions: List<DomainRegion>, offset: Int, fileEndOffset: Int): List<DomainRegion> =
        regions.asSequence()
            .filter { region -> containsAt(region, offset, fileEndOffset) }
            .sortedWith(REGION_ORDER)
            .toList()

    fun containsAt(region: DomainRegion, offset: Int, fileEndOffset: Int): Boolean =
        region.location?.rangeSpan?.containsAt(offset, fileEndOffset) == true

    fun rangeLength(region: DomainRegion): Int {
        val start = region.rangeStartOffset ?: return Int.MAX_VALUE
        val end = region.rangeEndOffset ?: return Int.MAX_VALUE
        return end - start
    }

    private val REGION_ORDER =
        compareBy<DomainRegion>(
            DomainRegionSelection::rangeLength,
            { region -> domainRank(region.domain) },
            { region -> rootRank(region.root) }
        )

    private fun domainRank(domain: DomainKind): Int = when (domain) {
        DomainKind.SCRIPT -> 0
        DomainKind.CONFIGURATION -> 1
        DomainKind.DESCRIPTION -> 2
        DomainKind.UNKNOWN -> 3
    }

    private fun rootRank(root: DomainRoot): Int = when (root) {
        is DomainRoot.Namespace -> 0
        is DomainRoot.Global -> 1
        is DomainRoot.Unknown -> 2
    }
}
