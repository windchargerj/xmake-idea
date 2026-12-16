package io.xmake.lang.xmake.description.scope

/**
 * Xmake's configuration scope kind, such as `target`, `option` or a registered keyword.
 * Both `target("app")` and `option("fast")` enter the same execution domain (`DomainKind.CONFIGURATION`).
 * Their scope kinds determine which configuration APIs apply. Keywords are case-sensitive.
 */
sealed interface ConfigurationDomainType {

    data object TARGET : ConfigurationDomainType
    data object OPTION : ConfigurationDomainType
    data object PACKAGE : ConfigurationDomainType
    data object TASK : ConfigurationDomainType
    data object RULE : ConfigurationDomainType
    data object TOOLCHAIN : ConfigurationDomainType

    data class Custom(val keyword: String) : ConfigurationDomainType {
        init {
            require(keyword.isNotBlank()) { "Custom configuration domain keyword must not be blank" }
        }
    }

    /** Execution regions use null when no single concrete scope kind can be selected. */
    data object UNKNOWN : ConfigurationDomainType

    companion object {
        val builtins: List<ConfigurationDomainType> by lazy {
            listOf(
                TARGET,
                OPTION,
                PACKAGE,
                TASK,
                RULE,
                TOOLCHAIN,
            )
        }

        /**
         * These whole-file scopes use separate interpreters and never appear in the project catalog.
         * Check the list against xmake sources on upgrade (verified with 3.1.2). The addon interpreter
         * reads `addon.lua` separately.
         */
        val unmodelledScopeKinds: Set<String> = setOf("platform", "language", "theme")

        fun forScopeKind(scopeKind: String): ConfigurationDomainType? {
            if (scopeKind.isBlank() || scopeKind in unmodelledScopeKinds) {
                return null
            }
            return byKeyword[scopeKind] ?: Custom(scopeKind)
        }

        fun forScopeKinds(scopeKinds: Collection<String>): List<ConfigurationDomainType> {
            if (scopeKinds.isEmpty()) return builtins
            return scopeKinds.mapNotNullTo(builtins.toMutableSet(), ::forScopeKind).toList()
        }

        private val byKeyword: Map<String, ConfigurationDomainType> by lazy {
            builtins.associateBy { it.toDescriptionKeyword() }
        }
    }
}
