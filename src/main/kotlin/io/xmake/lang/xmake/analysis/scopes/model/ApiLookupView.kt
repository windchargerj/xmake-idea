package io.xmake.lang.xmake.analysis.scopes.model

import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind

/** [primary] is a stable position for presentation. Only [possibleScopes] provide lookup evidence. */
sealed class ApiLookupView {
    abstract val primary: ExecutionScope
    abstract val possibleScopes: List<ExecutionScope>

    data class Direct(override val primary: ExecutionScope) : ApiLookupView() {
        override val possibleScopes = listOf(primary)
    }

    /** Different environments can reach the same statement without a function call. */
    data class Branches(override val possibleScopes: List<ExecutionScope>) : ApiLookupView() {
        init {
            require(possibleScopes.size > 1)
        }

        override val primary get() = possibleScopes.first()
    }

    data class Callers(override val possibleScopes: List<ExecutionScope>) : ApiLookupView() {
        init {
            require(possibleScopes.isNotEmpty())
        }

        override val primary get() = possibleScopes.first()
    }

    /** Keep the definition site for the editor without treating it as a call site. */
    data class UnknownCallers(override val primary: ExecutionScope) : ApiLookupView() {
        override val possibleScopes = emptyList<ExecutionScope>()
    }

    inline fun anyScope(predicate: (ExecutionScope) -> Boolean): Boolean = possibleScopes.any(predicate)

    inline fun allScopes(predicate: (ExecutionScope) -> Boolean): Boolean =
        possibleScopes.isNotEmpty() && possibleScopes.all(predicate)

    /** Only completion can suggest APIs from the definition when callers are unknown. */
    fun forCompletion(): ApiLookupView = if (this is UnknownCallers) Direct(primary) else this

    val hasScriptScope: Boolean get() = anyScope { it.isScript }

    /** Script hooks keep lexical captures. Description globals need a description or configuration caller. */
    val includesEnvironmentBindings: Boolean get() = anyScope { it.isDescription || it.isConfiguration }

    internal val commonDescriptionApiScopeKind: ConfigurationScopeKind?
        get() {
            val kind = primary.descriptionApiScopeKind ?: return null
            return kind.takeIf { allScopes { scope -> scope.descriptionApiScopeKind == kind } }
        }

    companion object {
        val DESCRIPTION_GLOBAL_ROOT = Direct(ExecutionScope.Description())
        val SCRIPT_GLOBAL_ROOT = Direct(ExecutionScope.Script())

        fun configuration(
            scopeKind: ConfigurationScopeKind,
            root: DomainRoot = DomainRoot.Global,
        ): ApiLookupView {
            val kinds = if (scopeKind == ConfigurationScopeKind.UNKNOWN) emptySet() else setOf(scopeKind)
            return Direct(ExecutionScope.Configuration(kinds, root))
        }
    }
}
