package io.xmake.lang.xmake.catalog.policy

/** Exact policy name exported by the selected Xmake runtime. */
@JvmInline
value class XMakePolicyName(val value: String) {
    override fun toString(): String = value
}

/**
 * Opaque serialized token from the runtime policy export.
 *
 * The token retains transport type distinctions such as JSON `true` versus
 * JSON `"true"`, but does not establish a typed Xmake default value.
 */
@JvmInline
value class XMakePolicyDefaultToken(val value: String) {
    override fun toString(): String = value
}

/**
 * Knowledge available for a policy's value schema.
 *
 * The current exporter omits declared type and allowed values. A partial fact
 * therefore records only its opaque exported-default token and must not be
 * interpreted as a complete schema or authoritative default.
 */
sealed interface XMakePolicyValueSchema {
    data class Partial(val exportedDefault: XMakePolicyDefaultToken) : XMakePolicyValueSchema

    data object Unknown : XMakePolicyValueSchema
}

data class XMakePolicyDefinition(
    val name: XMakePolicyName,
    val description: String,
    val valueSchema: XMakePolicyValueSchema,
)

/** Raw policy definitions exported by the selected Xmake runtime. */
class XMakeRuntimePolicyFacts(definitions: List<XMakePolicyDefinition> = emptyList()) {
    private val definitionSnapshot = definitions.toList()

    val definitions: List<XMakePolicyDefinition>
        get() = definitionSnapshot.toList()

    override fun equals(other: Any?): Boolean =
        other is XMakeRuntimePolicyFacts && definitionSnapshot == other.definitionSnapshot

    override fun hashCode(): Int = definitionSnapshot.hashCode()
}
