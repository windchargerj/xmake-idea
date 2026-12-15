package io.xmake.lang.xmake.analysis.context
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier

object LookupContext {

    fun forStructuralEntry(
        entryName: String,
        statementStart: Int,
        identifierOffset: Int,
        regions: List<DomainRegion>,
        scopeKinds: Collection<String> = emptyList(),
    ): ApiLookupView? {
        if (!isStructuralEntry(entryName, scopeKinds)) {
            return null
        }

        val fileEndOffset = regions.maxOfOrNull { it.rangeEndOffset ?: 0 } ?: 0
        val regionsAtIdentifier = DomainRegionSelection.regionsAt(regions, identifierOffset, fileEndOffset)

        if (regionsAtIdentifier.none { region -> region.isOpenedByStructuralEntry(entryName, statementStart, scopeKinds) }) {
            return null
        }

        val parentRegion = regionsAtIdentifier
            .firstOrNull { region -> !region.isOpenedByStructuralEntry(entryName, statementStart, scopeKinds) }
            ?: return ApiLookupView.DESCRIPTION_GLOBAL_ROOT

        return ApiLookupView(
            domain = parentRegion.domain,
            root = parentRegion.root,
            configurationType = parentRegion.configurationType
        )
    }

    private fun DomainRegion.isOpenedByStructuralEntry(
        entryName: String,
        statementStart: Int,
        scopeKinds: Collection<String>,
    ): Boolean {
        if (rangeStartOffset != statementStart) {
            return false
        }

        val entryCall = DescriptionScopeCallClassifier.classify(entryName, scopeKinds)
        if (entryCall is DescriptionScopeCall.ConfigurationEntry &&
            domain == DomainKind.CONFIGURATION &&
            configurationType == entryCall.type
        ) {
            return true
        }

        return entryCall is DescriptionScopeCall.NamespaceEntry &&
            domain == DomainKind.DESCRIPTION &&
            root is DomainRoot.Namespace
    }

    private fun isStructuralEntry(functionName: String, scopeKinds: Collection<String>): Boolean =
        DescriptionScopeCallClassifier.isStructuralEntry(functionName, scopeKinds)
}
