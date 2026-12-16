package io.xmake.lang.xmake.analysis.scopes.model

import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind

/** One execution environment, independent of how a function was reached. */
sealed class ExecutionScope(val domain: DomainKind) {
    abstract val root: DomainRoot

    data class Description(override val root: DomainRoot = DomainRoot.Global) : ExecutionScope(DomainKind.DESCRIPTION)

    /** A branch join may retain several kinds. An empty set means the kind is unknown. */
    data class Configuration(
        val possibleKinds: Set<ConfigurationScopeKind>,
        override val root: DomainRoot = DomainRoot.Global,
    ) : ExecutionScope(DomainKind.CONFIGURATION) {
        init {
            require(ConfigurationScopeKind.UNKNOWN !in possibleKinds)
        }
    }

    data class Script(override val root: DomainRoot = DomainRoot.Global) : ExecutionScope(DomainKind.SCRIPT)

    data object Unknown : ExecutionScope(DomainKind.UNKNOWN) {
        override val root = DomainRoot.Unknown
    }

    val configurationScopeKind: ConfigurationScopeKind?
        get() = (this as? Configuration)?.possibleKinds?.singleOrNull()

    /** Both description roots use target APIs without entering a target configuration. */
    internal val descriptionApiScopeKind: ConfigurationScopeKind?
        get() = when (this) {
            is Description -> ConfigurationScopeKind.TARGET
            is Configuration -> configurationScopeKind
            is Script, Unknown -> null
        }

    val isDescription: Boolean get() = this is Description
    val isConfiguration: Boolean get() = this is Configuration
    val isScript: Boolean get() = this is Script
    val isNamespaceRoot: Boolean get() = root is DomainRoot.Namespace
}
