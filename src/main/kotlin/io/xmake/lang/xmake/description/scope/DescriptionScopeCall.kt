package io.xmake.lang.xmake.description.scope

/** A namespace changes the name root. A configuration call selects or ends a scope of its kind. */
sealed interface DescriptionScopeCall {
    data object NamespaceEntry : DescriptionScopeCall
    data object NamespaceEnd : DescriptionScopeCall
    data class ConfigurationEntry(val scopeKind: ConfigurationScopeKind) : DescriptionScopeCall
    data class ConfigurationEnd(val scopeKind: ConfigurationScopeKind) : DescriptionScopeCall
}
