package io.xmake.lang.xmake.catalog.policy

/**
 * Canonical runtime policy catalog payload.
 *
 * Canonicalization collapses only identical definitions and establishes a
 * deterministic exact-value order. Conflicting definitions with the same
 * name remain separate facts; no winner or typed schema is inferred.
 */
class XMakePolicyCatalog private constructor(
    private val definitionSnapshot: List<XMakePolicyDefinition>,
) {
    val definitions: List<XMakePolicyDefinition>
        get() = definitionSnapshot.toList()

    override fun equals(other: Any?): Boolean =
        other is XMakePolicyCatalog && definitionSnapshot == other.definitionSnapshot

    override fun hashCode(): Int = definitionSnapshot.hashCode()

    companion object {
        fun from(facts: XMakeRuntimePolicyFacts): XMakePolicyCatalog =
            XMakePolicyCatalog(canonicalDefinitions(facts.definitions))
    }
}

private fun canonicalDefinitions(
    definitions: List<XMakePolicyDefinition>,
): List<XMakePolicyDefinition> = definitions
    .distinct()
    .sortedWith(
        compareBy<XMakePolicyDefinition> { it.name.value }
            .thenBy { it.description }
            .thenBy { definition ->
                when (definition.valueSchema) {
                    XMakePolicyValueSchema.Unknown -> 0
                    is XMakePolicyValueSchema.Partial -> 1
                }
            }
            .thenBy { definition ->
                (definition.valueSchema as? XMakePolicyValueSchema.Partial)
                    ?.exportedDefault
                    ?.value
                    .orEmpty()
            },
    )
