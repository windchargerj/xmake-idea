package io.xmake.lang.xmake.analysis.lookup

import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation

/**
 * The execution state at one source position. [location] records the query offset within
 * [region], and [issues] contains only diagnostics covering that offset.
 */
data class DomainState(
    val location: SemanticLocation,
    val region: DomainRegion,
    val issues: List<DescriptionScopeIssue> = emptyList(),
) {
    val lookupView: ApiLookupView get() = region.lookupView
    val domain: DomainKind get() = region.domain
    val configurationScopeKind: ConfigurationScopeKind? get() = region.configurationScopeKind
    val root: DomainRoot get() = region.root
    val evidenceSource: DomainEvidenceSource get() = region.evidenceSource
}

/** Position queries expose the primary scope. Semantic queries use the whole [lookupView]. */
data class DomainRegion(
    val id: String,
    val name: String? = null,
    val location: SemanticLocation? = null,
    val lookupView: ApiLookupView,
    val evidenceSource: DomainEvidenceSource = DomainEvidenceSource.UNKNOWN,
) {
    val domain: DomainKind get() = lookupView.primary.domain
    val configurationScopeKind: ConfigurationScopeKind? get() = lookupView.primary.configurationScopeKind
    val root: DomainRoot get() = lookupView.primary.root

    val rangeStartOffset: Int?
        get() = location?.rangeStartOffset

    val rangeEndOffset: Int?
        get() = location?.rangeEndOffset

    internal fun stateAt(fileIdentity: FileIdentity, offset: Int, issues: List<DescriptionScopeIssue>): DomainState =
        DomainState(
            location = SemanticLocation(
                fileIdentity = fileIdentity,
                offset = offset,
                rangeStartOffset = rangeStartOffset ?: offset,
                rangeEndOffset = rangeEndOffset ?: offset
            ),
            region = this,
            issues = issues
        )

    init {
        require(id.isNotBlank()) { "id must not be blank" }
        require(name == null || name.isNotBlank()) { "name must not be blank" }
    }
}

enum class DomainEvidenceSource {
    PARSED,
    RECOVERED,
    UNKNOWN
}
