package io.xmake.lang.xmake.description.scope

/**
 * Xmake's configuration scope kind, such as `target`, `option` or a registered keyword.
 * Both `target("app")` and `option("fast")` enter the same execution domain (`DomainKind.CONFIGURATION`).
 * Their scope kinds determine which configuration APIs apply. Keywords are case-sensitive.
 */
sealed interface ConfigurationScopeKind {

    data object TARGET : ConfigurationScopeKind
    data object OPTION : ConfigurationScopeKind
    data object PACKAGE : ConfigurationScopeKind
    data object TASK : ConfigurationScopeKind
    data object RULE : ConfigurationScopeKind
    data object TOOLCHAIN : ConfigurationScopeKind

    data class Custom(val keyword: String) : ConfigurationScopeKind {
        init {
            require(keyword.isNotBlank()) { "Custom configuration domain keyword must not be blank" }
        }
    }

    /** Catalog sentinel. Execution scopes retain the set of possible concrete kinds. */
    data object UNKNOWN : ConfigurationScopeKind

    companion object {
        val builtins: List<ConfigurationScopeKind> by lazy {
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

        fun forScopeKind(scopeKind: String): ConfigurationScopeKind? {
            if (scopeKind.isBlank() || scopeKind in unmodelledScopeKinds) {
                return null
            }
            return byKeyword[scopeKind] ?: Custom(scopeKind)
        }

        fun forScopeKinds(scopeKinds: Collection<String>): List<ConfigurationScopeKind> {
            if (scopeKinds.isEmpty()) return builtins
            return scopeKinds.mapNotNullTo(builtins.toMutableSet(), ::forScopeKind).toList()
        }

        private val byKeyword: Map<String, ConfigurationScopeKind> by lazy {
            builtins.associateBy { it.toDescriptionKeyword() }
        }
    }
}
