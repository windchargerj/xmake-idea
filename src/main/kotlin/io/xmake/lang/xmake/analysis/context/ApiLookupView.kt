package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType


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

    /** Xmake's description root has the target scope kind, without opening a named target. */
    internal val descriptionScopeType: ConfigurationDomainType?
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

    val isNamespaceRoot: Boolean
        get() = root is DomainRoot.Namespace

    /** The same root in another domain. Caller scopes belong to the old domain and are
     *  cleared: the view itself is the scope of the switched domain. */
    fun withDomain(
        domain: DomainKind,
        configurationType: ConfigurationDomainType? = this.configurationType.takeIf {
            domain == DomainKind.CONFIGURATION
        }
    ): ApiLookupView {
        val normalizedConfigurationType = configurationType.takeIf { domain == DomainKind.CONFIGURATION }
        return if (this.domain == domain && this.configurationType == normalizedConfigurationType) {
            this
        } else {
            ApiLookupView(
                domain = domain,
                root = root,
                configurationType = normalizedConfigurationType,
                callersUnknown = callersUnknown
            )
        }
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
                callingScopes = state.callingScopes.map { region ->
                    ApiLookupView(
                        domain = region.domain,
                        root = region.root,
                        configurationType = region.configurationType
                    )
                },
                callersUnknown = state.callersUnknown
            )
    }
}
