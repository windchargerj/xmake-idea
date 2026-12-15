package io.xmake.lang.xmake.catalog.policy

import junit.framework.TestCase

class XMakePolicyCatalogTest : TestCase() {

    fun testCanonicalEqualityIgnoresRawOrderAndIdenticalDuplicates() {
        val first = definition("b", "second", "true")
        val second = definition("a", "first", "\"false\"")
        val catalog = XMakePolicyCatalog.from(
            XMakeRuntimePolicyFacts(listOf(first, second, first)),
        )
        val equivalent = XMakePolicyCatalog.from(
            XMakeRuntimePolicyFacts(listOf(second, first)),
        )

        assertEquals(catalog, equivalent)
        assertEquals(catalog.hashCode(), equivalent.hashCode())
        assertEquals(listOf(second, first), catalog.definitions)
    }

    fun testConflictingSameNameDefinitionsRemainSeparate() {
        val booleanDefinition = definition("same", "description", "false")
        val stringDefinition = definition("same", "description", "\"false\"")
        val catalog = XMakePolicyCatalog.from(
            XMakeRuntimePolicyFacts(listOf(stringDefinition, booleanDefinition)),
        )

        assertEquals(listOf(stringDefinition, booleanDefinition).toSet(), catalog.definitions.toSet())
        assertEquals(2, catalog.definitions.size)
    }

    fun testUnknownAndPartialDefinitionsRemainDistinct() {
        val unknown = XMakePolicyDefinition(
            name = XMakePolicyName("same"),
            description = "description",
            valueSchema = XMakePolicyValueSchema.Unknown,
        )
        val partial = definition("same", "description", "")
        val catalog = XMakePolicyCatalog.from(XMakeRuntimePolicyFacts(listOf(partial, unknown)))

        assertEquals(listOf(unknown, partial), catalog.definitions)
    }

    fun testCanonicalizationPreservesExactTextAndGetterIsolation() {
        val exact = definition(" Name ", " Description ", "\"false\"")
        val blank = definition("", "", "")
        val catalog = XMakePolicyCatalog.from(XMakeRuntimePolicyFacts(listOf(exact, blank)))
        val exposed = catalog.definitions
        try {
            (exposed as MutableList<XMakePolicyDefinition>) += definition("other", "other", "true")
        } catch (_: UnsupportedOperationException) {
            // An immutable returned copy is also acceptable.
        }

        assertEquals(listOf(blank, exact), catalog.definitions)
    }

    fun testEmptyRawFactsProduceAnEmptyCatalogPayload() {
        assertTrue(XMakePolicyCatalog.from(XMakeRuntimePolicyFacts()).definitions.isEmpty())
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
