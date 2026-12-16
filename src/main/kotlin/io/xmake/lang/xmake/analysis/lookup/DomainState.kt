package io.xmake.lang.xmake.analysis.lookup

import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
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
    val configurationType: ConfigurationDomainType? get() = region.configurationType
    val root: DomainRoot get() = region.root
    val evidenceSource: DomainEvidenceSource get() = region.evidenceSource
}

/** The namespace used to qualify names. A configuration or script can retain its enclosing namespace. */
sealed interface DomainRoot {

    data object Global : DomainRoot

    data class Namespace(
        val name: String?,
        val parent: DomainRoot = Global,
        val identity: String = name ?: "<anonymous>"
    ) : DomainRoot {

        val identityPath: List<String>
            get() = when (parent) {
                is Namespace -> parent.identityPath + identity
                Global, Unknown -> listOf(identity)
            }

        val depth: Int
            get() = when (parent) {
                is Namespace -> parent.depth + 1
                Global, Unknown -> 1
            }

        init {
            require(name == null || name.isNotBlank()) { "name must not be blank" }
            require(identity.isNotBlank()) { "identity must not be blank" }
        }
    }

    data object Unknown : DomainRoot
}

internal fun namespaceDepth(root: DomainRoot): Int =
    when (root) {
        DomainRoot.Global,
        DomainRoot.Unknown -> 0
        is DomainRoot.Namespace -> root.depth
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
    val configurationType: ConfigurationDomainType? get() = lookupView.primary.configurationType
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
