package io.xmake.lang.xmake.description.scope

/** Scope names are case-sensitive. Built-ins take precedence over runtime registrations. */
object DescriptionScopeCallClassifier {

    const val NAMESPACE_ENTRY_NAME = "namespace"
    const val NAMESPACE_END_NAME = "namespace_end"

    private val configurationEntries: Map<String, ConfigurationDomainType> =
        ConfigurationDomainType.builtins.associateBy { it.toDescriptionKeyword() }

    private val configurationEnds: Map<String, ConfigurationDomainType> =
        configurationEntries.mapKeys { (keyword, _) -> "${keyword}_end" }

    val structuralEntryNames: Set<String> =
        configurationEntries.keys + NAMESPACE_ENTRY_NAME

    fun structuralEntryNames(scopeKinds: Collection<String>): Set<String> {
        if (scopeKinds.isEmpty()) return structuralEntryNames
        val names = configurationEntries.keys.toMutableSet()
        scopeKinds.filterTo(names, ::isModelledCustomScopeKind)
        names += NAMESPACE_ENTRY_NAME
        return names
    }

    fun isStructuralEntry(name: String, scopeKinds: Collection<String> = emptyList()): Boolean =
        when (classify(name, scopeKinds)) {
            DescriptionScopeCall.NamespaceEntry,
            is DescriptionScopeCall.ConfigurationEntry -> true
            else -> false
        }

    fun isStructuralEnd(name: String, scopeKinds: Collection<String> = emptyList()): Boolean =
        when (classify(name, scopeKinds)) {
            DescriptionScopeCall.NamespaceEnd,
            is DescriptionScopeCall.ConfigurationEnd -> true
            else -> false
        }

    fun isStructural(name: String, scopeKinds: Collection<String> = emptyList()): Boolean =
        classify(name, scopeKinds) != null

    fun classify(name: String, scopeKinds: Collection<String> = emptyList()): DescriptionScopeCall? =
        when (name) {
            NAMESPACE_ENTRY_NAME -> DescriptionScopeCall.NamespaceEntry
            NAMESPACE_END_NAME -> DescriptionScopeCall.NamespaceEnd
            else -> configurationEntries[name]
                ?.let(DescriptionScopeCall::ConfigurationEntry)
                ?: configurationEnds[name]?.let(DescriptionScopeCall::ConfigurationEnd)
                ?: classifyRuntimeScopeKind(name, scopeKinds)
        }

    private fun classifyRuntimeScopeKind(
        name: String,
        scopeKinds: Collection<String>,
    ): DescriptionScopeCall? {
        if (scopeKinds.isEmpty()) return null
        if (isModelledCustomScopeKind(name) && name in scopeKinds) {
            return DescriptionScopeCall.ConfigurationEntry(ConfigurationDomainType.Custom(name))
        }
        if (!name.endsWith("_end")) return null
        val base = name.removeSuffix("_end")
        if (!isModelledCustomScopeKind(base) || base !in scopeKinds) return null
        return DescriptionScopeCall.ConfigurationEnd(ConfigurationDomainType.Custom(base))
    }

    private fun isModelledCustomScopeKind(kind: String): Boolean =
        kind.isNotBlank() &&
            kind !in configurationEntries &&
            kind !in ConfigurationDomainType.unmodelledScopeKinds
}
