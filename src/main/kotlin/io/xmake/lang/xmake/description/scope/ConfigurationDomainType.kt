package io.xmake.lang.xmake.description.scope

/** The configuration scopes a description file opens by keyword: the six built-ins and any scope
 *  kind the project's interpreter registers at runtime, such as `xpack`. A custom keyword is the
 *  kind as xmake registers it, and xmake's API names are case-sensitive. */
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

        /** The scope kinds xmake defines in interpreters of its own and loads a whole `xmake.lua`
         *  as (`interp:make("<kind>", true, false)`: `core/platform/platform.lua` line 465,
         *  `core/language/language.lua` line 279, `core/theme/theme.lua` line 146), with no
         *  `<kind>_end`; no catalog lists their APIs. The `addon` scope is no such kind: xmake reads
         *  it from a file named `addon.lua` (`core/package/addon.lua` line 48).
         *
         *  Source stability: unlike the deprecated root aliases and the task items, this set cannot
         *  be read from the xmake binary in use. Verified against xmake 3.1.2: the dump's
         *  `interpreter.api_definitions` carries `option`/`package`/`rule`/`target`/`task`/
         *  `toolchain` prefixes and nothing under `platform.`/`language.`/`theme.`, because those
         *  three live in interpreters xmake creates only when it loads such a file. The drift is
         *  asymmetric: xmake removing a kind only leaves its files unjudged (silent, safe), while
         *  xmake adding a new whole-file kind would leave those files judged until this set grows.
         *  The set is therefore source-verified against the xmake in use and re-checked on every
         *  catalog refresh; a new kind is a release review item, not a runtime-derived fact. */
        val unmodelledScopeKinds: Set<String> = setOf("platform", "language", "theme")

        /** The type of a scope kind as xmake registers it: a builtin keyword's own type,
         *  otherwise a custom kind. Null for a blank kind and for a kind no catalog models
         *  (`unmodelledScopeKinds`). */
        fun forScopeKind(scopeKind: String): ConfigurationDomainType? {
            if (scopeKind.isBlank() || scopeKind in unmodelledScopeKinds) {
                return null
            }
            return byKeyword[scopeKind] ?: Custom(scopeKind)
        }

        /** The types the description of a project opens scopes of: the built-ins and every scope
         *  kind its interpreter registers at runtime. */
        fun forScopeKinds(scopeKinds: Collection<String>): List<ConfigurationDomainType> {
            if (scopeKinds.isEmpty()) return builtins
            val types = linkedSetOf<ConfigurationDomainType>()
            types.addAll(builtins)
            scopeKinds.forEach { kind ->
                forScopeKind(kind)?.let(types::add)
            }
            return types.toList()
        }

        private val byKeyword: Map<String, ConfigurationDomainType> by lazy {
            builtins.associateBy { it.toDescriptionKeyword() }
        }
    }
}
