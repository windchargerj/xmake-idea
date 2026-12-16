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
        requireValidExecutionScope(domain, configurationType, callingScopes, callersUnknown)
    }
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

/**
 * A source range recorded by the interpreter. [domain] identifies where the code runs,
 * [root] identifies its namespace, and [configurationType] is the scope kind when known.
 * A local function may inherit several [callingScopes].
 */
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

    internal fun stateAt(fileIdentity: FileIdentity, offset: Int, issues: List<DescriptionScopeIssue>): DomainState =
        DomainState(
            location = SemanticLocation(
                fileIdentity = fileIdentity,
                offset = offset,
                rangeStartOffset = rangeStartOffset ?: offset,
                rangeEndOffset = rangeEndOffset ?: offset
            ),
            domain = domain,
            configurationType = configurationType,
            root = root,
            region = this,
            evidenceSource = evidenceSource,
            issues = issues,
            callingScopes = callingScopes,
            callersUnknown = callersUnknown
        )

    init {
        require(id.isNotBlank()) { "id must not be blank" }
        require(name == null || name.isNotBlank()) { "name must not be blank" }
        requireValidExecutionScope(domain, configurationType, callingScopes, callersUnknown)
    }
}

// Branches can agree on CONFIGURATION while selecting different scope kinds. In that case the kind is null.
private fun requireValidExecutionScope(
    domain: DomainKind,
    scopeKind: ConfigurationDomainType?,
    callingScopes: List<DomainRegion>,
    callersUnknown: Boolean,
) {
    require(domain == DomainKind.CONFIGURATION || scopeKind == null) {
        "configurationType is only valid for configuration domains"
    }
    require(scopeKind != ConfigurationDomainType.UNKNOWN) {
        "configurationType must be a concrete configuration kind"
    }
    require(!callersUnknown || callingScopes.isEmpty()) {
        "unknown callers carry no calling scopes"
    }
}

enum class DomainEvidenceSource {
    PARSED,
    RECOVERED,
    UNKNOWN
}
