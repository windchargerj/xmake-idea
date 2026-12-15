package io.xmake.lang.xmake.description.scope

/** What a called name opens or closes in a description file. The names compare exactly:
 *  xmake's API names are case-sensitive, `TARGET()` is `unknown interface` to it. */
object DescriptionScopeCallClassifier {

    const val NAMESPACE_ENTRY_NAME = "namespace"
    const val NAMESPACE_END_NAME = "namespace_end"

    /** The keyword each builtin type opens a configuration scope with: the six kinds
     *  `core/project/project.lua` loads a description for through `project._load_scope`
     *  (target, the kind of the root (`project.interpreter`), option, rule, task, toolchain
     *  and package). The scope kinds the project's xmake registers at runtime are judged
     *  in [classifyRuntimeScopeKind]. */
    private val configurationEntries: Map<String, ConfigurationDomainType> =
        ConfigurationDomainType.builtins.associateBy { it.toDescriptionKeyword() }

    private val configurationEnds: Map<String, ConfigurationDomainType> =
        configurationEntries.mapKeys { (keyword, type) -> "${keyword}_end" }

    val structuralEntryNames: Set<String> =
        configurationEntries.keys + NAMESPACE_ENTRY_NAME

    fun structuralEntryNames(scopeKinds: Collection<String>): Set<String> {
        if (scopeKinds.isEmpty()) return structuralEntryNames
        val names = linkedSetOf<String>()
        names.addAll(configurationEntries.keys)
        scopeKinds.forEach { kind ->
            if (isModelledCustomScopeKind(kind)) {
                names.add(kind)
            }
        }
        names.add(NAMESPACE_ENTRY_NAME)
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
        if (name.endsWith("_end")) {
            val base = name.removeSuffix("_end")
            if (isModelledCustomScopeKind(base) && base in scopeKinds) {
                return DescriptionScopeCall.ConfigurationEnd(ConfigurationDomainType.Custom(base))
            }
        }
        return null
    }

    private fun isModelledCustomScopeKind(kind: String): Boolean =
        kind.isNotBlank() &&
            kind !in configurationEntries &&
            kind !in ConfigurationDomainType.unmodelledScopeKinds
}
