package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue
import io.xmake.lang.xmake.language.source.SemanticLocation

data class DomainState(
    val location: SemanticLocation,
    val domain: DomainKind,
    val configurationType: ConfigurationDomainType? = null,
    val root: DomainRoot = DomainRoot.Unknown,
    val region: DomainRegion? = null,
    val evidenceSource: DomainEvidenceSource = DomainEvidenceSource.UNKNOWN,
    val issues: List<DescriptionScopeIssue> = emptyList(),
    val callingScopes: List<DomainRegion> = emptyList(),
    val callersUnknown: Boolean = false
) {

    init {
        require(domain == DomainKind.CONFIGURATION || configurationType == null) {
            "configurationType is only valid for configuration domains"
        }
    }
}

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

/** How deep a domain root sits: every namespace step adds one, and a file
 *  without a namespace adds none. */
internal fun namespaceDepth(root: DomainRoot): Int =
    when (root) {
        DomainRoot.Global,
        DomainRoot.Unknown -> 0
        is DomainRoot.Namespace -> root.depth
    }

data class DomainRegion(
    val id: String,
    val name: String? = null,
    val location: SemanticLocation? = null,
    val domain: DomainKind = DomainKind.UNKNOWN,
    val configurationType: ConfigurationDomainType? = null,
    val root: DomainRoot = DomainRoot.Unknown,
    val evidenceSource: DomainEvidenceSource = DomainEvidenceSource.UNKNOWN,
    val callingScopes: List<DomainRegion> = emptyList(),
    val callersUnknown: Boolean = false
) {

    val rangeStartOffset: Int?
        get() = location?.rangeStartOffset

    val rangeEndOffset: Int?
        get() = location?.rangeEndOffset

    init {
        require(id.isNotBlank()) { "id must not be blank" }
        require(name == null || name.isNotBlank()) { "name must not be blank" }
        require(domain == DomainKind.CONFIGURATION || configurationType == null) {
            "configurationType is only valid for configuration domains"
        }
    }
}

enum class DomainEvidenceSource {
    PARSED,
    RECOVERED,
    UNKNOWN
}
