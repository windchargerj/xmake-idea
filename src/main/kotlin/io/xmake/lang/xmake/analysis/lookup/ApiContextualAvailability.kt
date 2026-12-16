package io.xmake.lang.xmake.analysis.lookup

import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword

/** Availability checks and diagnostic messages share the same list of allowed domains. */
internal object ApiContextualAvailability {

    enum class Availability { AVAILABLE, UNAVAILABLE, UNKNOWN }

    fun isAvailable(api: ApiModel, context: ApiLookupView): Boolean =
        availabilityOf(api, context) == Availability.AVAILABLE

    /** Only an uncertain match can excuse a missing binding. An available member still needs its receiver. */
    fun availabilityOf(api: ApiModel, context: ApiLookupView): Availability {
        if (context is ApiLookupView.UnknownCallers) return Availability.UNKNOWN
        val domains = api.availabilityDomains()
        if (context.anyScope { scope -> domains.any { it.covers(scope) } }) return Availability.AVAILABLE
        for (scope in context.possibleScopes) {
            if (scope == ExecutionScope.Unknown) return Availability.UNKNOWN
            if (scope.isDescription && scope.root == DomainRoot.Unknown && AvailabilityDomain.NamespaceRoot in domains) {
                return Availability.UNKNOWN
            }
            if (scope !is ExecutionScope.Configuration || scope.configurationScopeKind != null) continue
            for (domain in domains) {
                if (domain !is AvailabilityDomain.Configuration) continue
                if (scope.possibleKinds.isEmpty() || domain.scopeKind in scope.possibleKinds) return Availability.UNKNOWN
            }
        }
        return Availability.UNAVAILABLE
    }

    fun describeContext(context: ApiLookupView): String =
        context.possibleScopes.joinToString(" or ", transform = ::describeScope).ifEmpty { "unknown callers" }

    fun describeAvailabilities(apis: Iterable<ApiModel>): List<String> =
        apis.flatMapTo(linkedSetOf()) { api -> api.availabilityDomains().map { it.describe() } }
            .toList()

    private fun describeScope(scope: ExecutionScope): String =
        when (scope) {
            is ExecutionScope.Description -> when (scope.root) {
                DomainRoot.Global -> DESCRIPTION_GLOBAL_ROOT
                is DomainRoot.Namespace -> DESCRIPTION_NAMESPACE_ROOT
                DomainRoot.Unknown -> "description domain (unknown root)"
            }

            is ExecutionScope.Configuration -> {
                val kinds = scope.possibleKinds
                    .map { it.toDescriptionKeyword() }.sorted().joinToString(" or ")
                "configuration domain (${kinds.ifEmpty { "unknown kind" }})"
            }
            is ExecutionScope.Script -> SCRIPT_DOMAIN
            ExecutionScope.Unknown -> UNKNOWN_DOMAIN
        }

    private fun configurationDomain(scopeKind: ConfigurationScopeKind?): String =
        "configuration domain (${scopeKind?.toDescriptionKeyword() ?: "all types"})"

    private const val DESCRIPTION_GLOBAL_ROOT = "description domain (global root)"
    private const val DESCRIPTION_NAMESPACE_ROOT = "description domain (namespace root)"
    private const val SCRIPT_DOMAIN = "script domain"
    private const val UNKNOWN_DOMAIN = "unknown domain"

    private fun ApiModel.availabilityDomains(): List<AvailabilityDomain> {
        if (isNamespaceEnd) return listOf(AvailabilityDomain.NamespaceRoot)
        return buildList {
            // The description root uses xmake's target scope kind.
            val targetItem = type is ApiType.DescriptionApi.ConfigurationItem &&
                configurationScopeKind == ConfigurationScopeKind.TARGET
            if (availability.isDescriptionAvailable || targetItem) add(AvailabilityDomain.Description)
            configurationAvailability()?.let { add(it) }
            if (availability.isScriptAvailable) add(AvailabilityDomain.Script)
        }
    }

    private fun ApiModel.configurationAvailability(): AvailabilityDomain.Configuration? {
        if (type is ApiType.DescriptionApi.ConfigurationItem || type is ApiType.DescriptionApi.ConfigurationDomainEnd) {
            if (!availability.isConfigurationAvailable) return null
            return AvailabilityDomain.Configuration(configurationScopeKind)
        }

        val visibleGlobal = type is ApiType.DescriptionApi.GlobalInterface &&
            CrossDomainVisibleInterfaces.isGlobalInterfaceVisibleInConfigurationDomain(registration)
        if (!visibleGlobal && !availability.isConfigurationAvailable) return null
        return AvailabilityDomain.Configuration(scopeKind = null)
    }

    private fun AvailabilityDomain.covers(scope: ExecutionScope): Boolean = when (this) {
        AvailabilityDomain.Description -> scope.isDescription
        AvailabilityDomain.NamespaceRoot -> scope.isDescription && scope.isNamespaceRoot
        is AvailabilityDomain.Configuration ->
            scope.isConfiguration && (scopeKind == null || scope.configurationScopeKind == scopeKind)
        AvailabilityDomain.Script -> scope.isScript
    }

    private fun AvailabilityDomain.describe(): String = when (this) {
        AvailabilityDomain.Description -> "description domain"
        AvailabilityDomain.NamespaceRoot -> DESCRIPTION_NAMESPACE_ROOT
        is AvailabilityDomain.Configuration -> configurationDomain(scopeKind)
        AvailabilityDomain.Script -> SCRIPT_DOMAIN
    }

    private sealed interface AvailabilityDomain {
        data object Description : AvailabilityDomain

        data object NamespaceRoot : AvailabilityDomain

        data class Configuration(val scopeKind: ConfigurationScopeKind?) : AvailabilityDomain

        data object Script : AvailabilityDomain
    }
}
