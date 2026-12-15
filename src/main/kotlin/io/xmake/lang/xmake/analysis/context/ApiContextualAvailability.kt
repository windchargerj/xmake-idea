package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword

/** Where an API can be written, in one table: [isAvailable] judges a call against it and
 *  [describeAvailabilities] names the places in the rejection message. */
internal object ApiContextualAvailability {

    fun isAvailable(api: ApiModel, context: ApiLookupView): Boolean =
        context.callersUnknown || api.availabilityDomains().any { domain ->
            context.scopes().any { scope -> domain.covers(scope) }
        }

    fun describeContext(context: ApiLookupView): String =
        context.scopes().joinToString(" or ") { scope -> describeScope(scope) }

    fun describeAvailabilities(apis: Iterable<ApiModel>): List<String> =
        apis.flatMapTo(linkedSetOf()) { api -> api.availabilityDomains().map { it.describe() } }
            .toList()

    private fun describeScope(scope: ApiLookupView): String =
        when (scope.domain) {
            DomainKind.DESCRIPTION ->
                if (scope.isNamespaceRoot) DESCRIPTION_NAMESPACE_ROOT else DESCRIPTION_GLOBAL_ROOT

            DomainKind.CONFIGURATION -> configurationDomain(scope.configurationType)
            DomainKind.SCRIPT -> SCRIPT_DOMAIN
            DomainKind.UNKNOWN -> UNKNOWN_DOMAIN
        }

    private fun configurationDomain(domainType: ConfigurationDomainType? = null): String =
        "configuration domain (${domainType?.toDescriptionKeyword() ?: "all types"})"

    private const val DESCRIPTION_GLOBAL_ROOT = "description domain (global root)"
    private const val DESCRIPTION_NAMESPACE_ROOT = "description domain (namespace root)"
    private const val SCRIPT_DOMAIN = "script domain"
    private const val UNKNOWN_DOMAIN = "unknown domain"

    private fun ApiModel.availabilityDomains(): List<AvailabilityDomain> {
        if (isNamespaceEnd) return listOf(AvailabilityDomain.NamespaceRoot)
        val domains = mutableListOf<AvailabilityDomain>()
        if (isReachableInTheDescription()) domains += AvailabilityDomain.Description
        when {
            type is ApiType.DescriptionApi.ConfigurationItem ||
                type is ApiType.DescriptionApi.ConfigurationDomainEnd ->
                if (availability.isConfigurationAvailable) {
                    domains += AvailabilityDomain.Configuration(configurationDomainType)
                }

            type is ApiType.DescriptionApi.GlobalInterface &&
                CrossDomainVisibleInterfaces.isGlobalInterfaceVisibleInConfigurationDomain(registration) ->
                domains += AvailabilityDomain.Configuration(domainType = null)

            availability.isConfigurationAvailable ->
                domains += AvailabilityDomain.Configuration(domainType = null)
        }
        if (availability.isScriptAvailable) domains += AvailabilityDomain.Script
        return domains
    }

    /** The description root has the scope kind `target` (`core/project/project.lua`,
     *  `project.interpreter`), so a target's API is in reach anywhere in the description
     *  (`core/base/interpreter.lua`, `_api_within_scope`). */
    private fun ApiModel.isReachableInTheDescription(): Boolean =
        availability.isDescriptionAvailable ||
            (
                type is ApiType.DescriptionApi.ConfigurationItem &&
                    configurationDomainType == ConfigurationDomainType.TARGET
                )

    private fun AvailabilityDomain.covers(scope: ApiLookupView): Boolean = when (this) {
        AvailabilityDomain.Description -> scope.isDescription
        AvailabilityDomain.NamespaceRoot -> scope.isDescription && scope.isNamespaceRoot
        is AvailabilityDomain.Configuration ->
            scope.isConfiguration && (domainType == null || scope.configurationType == domainType)
        AvailabilityDomain.Script -> scope.isScript
    }

    private fun AvailabilityDomain.describe(): String = when (this) {
        AvailabilityDomain.Description -> "description domain"
        AvailabilityDomain.NamespaceRoot -> DESCRIPTION_NAMESPACE_ROOT
        is AvailabilityDomain.Configuration -> configurationDomain(domainType)
        AvailabilityDomain.Script -> SCRIPT_DOMAIN
    }

    /** A place an API can be written in: the description domain, the root of a namespace in
     *  it, the script domain, or the configuration domain of every kind or of one kind. */
    private sealed interface AvailabilityDomain {
        data object Description : AvailabilityDomain

        data object NamespaceRoot : AvailabilityDomain

        data class Configuration(val domainType: ConfigurationDomainType?) : AvailabilityDomain

        data object Script : AvailabilityDomain
    }
}
