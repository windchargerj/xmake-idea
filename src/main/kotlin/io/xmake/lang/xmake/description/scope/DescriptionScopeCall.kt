package io.xmake.lang.xmake.description.scope

sealed interface DescriptionScopeCall {
    data object NamespaceEntry : DescriptionScopeCall
    data object NamespaceEnd : DescriptionScopeCall
    data class ConfigurationEntry(val type: ConfigurationDomainType) : DescriptionScopeCall
    data class ConfigurationEnd(val type: ConfigurationDomainType) : DescriptionScopeCall
}
