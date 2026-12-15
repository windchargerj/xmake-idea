package io.xmake.lang.xmake.catalog.policy

import junit.framework.TestCase

class XMakeRuntimePolicyFactsTest : TestCase() {

    fun testPolicyFactsPreserveExactTextOrderDuplicatesAndBlankRepresentation() {
        val first = definition(
            name = " Build.Cache ",
            description = " Exact description ",
            token = "true",
        )
        val duplicate = definition("duplicate", "first", "\"false\"")
        val facts = XMakeRuntimePolicyFacts(
            listOf(first, duplicate, duplicate, definition("", "", "")),
        )

        assertEquals(listOf(first, duplicate, duplicate, definition("", "", "")), facts.definitions)
        assertEquals(" Build.Cache ", facts.definitions.first().name.value)
        assertEquals(" Exact description ", facts.definitions.first().description)
        assertEquals("", facts.definitions.last().name.value)
        assertFalse(XMakePolicyName("Name") == XMakePolicyName("name"))
    }

    fun testOpaqueTokensPreserveJsonBooleanAndStringDistinction() {
        val booleanToken = XMakePolicyDefaultToken("false")
        val stringToken = XMakePolicyDefaultToken("\"false\"")

        assertFalse(booleanToken == stringToken)
        assertEquals("false", booleanToken.toString())
        assertEquals("\"false\"", stringToken.toString())
        assertEquals(
            XMakePolicyValueSchema.Partial(booleanToken),
            XMakePolicyValueSchema.Partial(XMakePolicyDefaultToken("false")),
        )
    }

    fun testPartialAndUnknownSchemaKnowledgeRemainDistinct() {
        val partial: XMakePolicyValueSchema =
            XMakePolicyValueSchema.Partial(XMakePolicyDefaultToken("true"))
        val unknown: XMakePolicyValueSchema = XMakePolicyValueSchema.Unknown

        assertFalse(partial == unknown)
        assertTrue(partial is XMakePolicyValueSchema.Partial)
        assertTrue(unknown is XMakePolicyValueSchema.Unknown)
    }

    fun testConstructorAndGetterDoNotExposeMutableAliases() {
        val input = mutableListOf(definition("first", "one", "true"))
        val facts = XMakeRuntimePolicyFacts(input)
        input.clear()

        assertEquals(listOf(definition("first", "one", "true")), facts.definitions)
        val exposed = facts.definitions
        try {
            (exposed as MutableList<XMakePolicyDefinition>) += definition("second", "two", "false")
        } catch (_: UnsupportedOperationException) {
            // An immutable returned copy is also acceptable.
        }
        assertEquals(listOf(definition("first", "one", "true")), facts.definitions)
    }

    fun testEqualityAndHashCodeIncludeOccurrenceOrderAndDuplicates() {
        val first = definition("first", "one", "true")
        val second = definition("second", "two", "\"false\"")
        val facts = XMakeRuntimePolicyFacts(listOf(first, second, second))
        val equivalent = XMakeRuntimePolicyFacts(listOf(first, second, second))

        assertEquals(facts, equivalent)
        assertEquals(facts.hashCode(), equivalent.hashCode())
        assertFalse(facts == XMakeRuntimePolicyFacts(listOf(second, first, second)))
        assertFalse(facts == XMakeRuntimePolicyFacts(listOf(first, second)))
    }

    fun testEmptyPolicyFactsAreAValidPayloadWithoutClaimingReadiness() {
        assertTrue(XMakeRuntimePolicyFacts().definitions.isEmpty())
    }

    private fun definition(
        name: String,
        description: String,
        token: String,
    ): XMakePolicyDefinition = XMakePolicyDefinition(
        name = XMakePolicyName(name),
        description = description,
        valueSchema = XMakePolicyValueSchema.Partial(XMakePolicyDefaultToken(token)),
    )
}
