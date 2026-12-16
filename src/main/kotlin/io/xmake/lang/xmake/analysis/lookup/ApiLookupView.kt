package io.xmake.lang.xmake.analysis.lookup

import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType

/** The domain and possible caller scopes used for API lookup, independent of source positions. */
data class ApiLookupView(
    val domain: DomainKind,
    val root: DomainRoot = DomainRoot.Unknown,
    val configurationType: ConfigurationDomainType? = null,
    val callingScopes: List<ApiLookupView> = emptyList(),
    val callersUnknown: Boolean = false
) {
    init {
        require(domain == DomainKind.CONFIGURATION || configurationType == null) {
            "configurationType is only valid for configuration domains"
        }
    }

    /** The scopes the code may run in: where a function is called, or the scope itself. */
    fun scopes(): List<ApiLookupView> = callingScopes.ifEmpty { listOf(this) }

    /**
     * Scope kind used to select description APIs. Both global and namespace roots use target APIs
     * while their execution domain stays [DomainKind.DESCRIPTION] and [configurationType] stays null.
     */
    internal val descriptionApiScopeKind: ConfigurationDomainType?
        get() = when (domain) {
            DomainKind.DESCRIPTION -> ConfigurationDomainType.TARGET
            DomainKind.CONFIGURATION -> configurationType
            DomainKind.SCRIPT, DomainKind.UNKNOWN -> null
        }

    val isDescription: Boolean
        get() = domain == DomainKind.DESCRIPTION

    val isConfiguration: Boolean
        get() = domain == DomainKind.CONFIGURATION

    val isScript: Boolean
        get() = domain == DomainKind.SCRIPT

    /** Script hooks keep lexical captures but lose the description environment. */
    val includesEnvironmentBindings: Boolean
        get() = !isScript

    val isNamespaceRoot: Boolean
        get() = root is DomainRoot.Namespace

    /** Changing domains keeps the root and discards the previous domain's caller scopes. */
    fun withDomain(
        domain: DomainKind,
        configurationType: ConfigurationDomainType? = this.configurationType
    ): ApiLookupView {
        val scopeKind = configurationType.takeIf { domain == DomainKind.CONFIGURATION }
        if (this.domain == domain && this.configurationType == scopeKind) return this
        return ApiLookupView(
            domain = domain,
            root = root,
            configurationType = scopeKind,
            callersUnknown = callersUnknown
        )
    }

    companion object {
        val DESCRIPTION_GLOBAL_ROOT = ApiLookupView(
            domain = DomainKind.DESCRIPTION,
            root = DomainRoot.Global
        )

        val SCRIPT_GLOBAL_ROOT = ApiLookupView(
            domain = DomainKind.SCRIPT,
            root = DomainRoot.Global
        )

        fun configuration(
            domainType: ConfigurationDomainType,
            root: DomainRoot = DomainRoot.Global
        ): ApiLookupView =
            ApiLookupView(
                domain = DomainKind.CONFIGURATION,
                root = root,
                configurationType = domainType
            )

        fun fromState(state: DomainState): ApiLookupView =
            ApiLookupView(
                domain = state.domain,
                root = state.root,
                configurationType = state.configurationType,
                callingScopes = state.callingScopes.map(DomainRegion::asLookupScope),
                callersUnknown = state.callersUnknown
            )
    }
}

/** One parent or caller contributes a single scope, without recursively expanding its callers. */
internal fun DomainRegion.asLookupScope(): ApiLookupView =
    ApiLookupView(domain = domain, root = root, configurationType = configurationType)
