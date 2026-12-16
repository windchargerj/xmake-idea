package io.xmake.lang.xmake.catalog.api

import junit.framework.TestCase

class XMakeRuntimeApiFactsTest : TestCase() {

    fun testExportFamiliesRemainIndependent() {
        val facts = XMakeRuntimeApiFacts(
            descriptionBuiltinApis = names("description_builtin"),
            descriptionBuiltinModuleApis = names("description_module"),
            descriptionScopeApis = names("description_scope"),
            scriptBuiltinApis = names("script_builtin"),
            scriptBuiltinModuleApis = names("script_module"),
            scriptExtensionModuleApis = names("script_extension"),
            scriptCallableModuleApis = names("script_callable"),
            scriptInstanceApis = names("script_instance"),
        )

        assertEquals(names("description_builtin"), facts.descriptionBuiltinApis)
        assertEquals(names("description_module"), facts.descriptionBuiltinModuleApis)
        assertEquals(names("description_scope"), facts.descriptionScopeApis)
        assertEquals(names("script_builtin"), facts.scriptBuiltinApis)
        assertEquals(names("script_module"), facts.scriptBuiltinModuleApis)
        assertEquals(names("script_extension"), facts.scriptExtensionModuleApis)
        assertEquals(names("script_callable"), facts.scriptCallableModuleApis)
        assertEquals(names("script_instance"), facts.scriptInstanceApis)
    }

    fun testNamesPreserveExactTextOrderDuplicatesAndBlankRepresentation() {
        val occurrences = names(" Module.Name ", "duplicate", "duplicate", "")
        val facts = XMakeRuntimeApiFacts(descriptionScopeApis = occurrences)

        assertEquals(occurrences, facts.descriptionScopeApis)
        assertEquals(" Module.Name ", facts.descriptionScopeApis.first().value)
        assertEquals("", facts.descriptionScopeApis.last().value)
        assertFalse(XMakeApiName("Name") == XMakeApiName("name"))
        assertEquals(" Module.Name ", XMakeApiName(" Module.Name ").toString())
    }

    fun testConstructorAndGettersDoNotExposeMutableAliases() {
        val input = mutableListOf(XMakeApiName("first"), XMakeApiName("second"))
        val facts = XMakeRuntimeApiFacts(scriptExtensionModuleApis = input)
        input.clear()

        assertEquals(names("first", "second"), facts.scriptExtensionModuleApis)
        val exposed = facts.scriptExtensionModuleApis
        try {
            (exposed as MutableList<XMakeApiName>) += XMakeApiName("third")
        } catch (_: UnsupportedOperationException) {
            // An immutable returned copy is also acceptable.
        }
        assertEquals(names("first", "second"), facts.scriptExtensionModuleApis)
    }

    fun testEqualityAndHashCodeIncludeOccurrenceOrderAndDuplicates() {
        val first = XMakeRuntimeApiFacts(descriptionScopeApis = names("a", "b", "b"))
        val equivalent = XMakeRuntimeApiFacts(descriptionScopeApis = names("a", "b", "b"))
        val reordered = XMakeRuntimeApiFacts(descriptionScopeApis = names("b", "a", "b"))
        val deduplicated = XMakeRuntimeApiFacts(descriptionScopeApis = names("a", "b"))

        assertEquals(first, equivalent)
        assertEquals(first.hashCode(), equivalent.hashCode())
        assertFalse(first == reordered)
        assertFalse(first == deduplicated)
    }

    fun testEmptyFactsAreAValidPayloadWithoutClaimingReadiness() {
        val facts = XMakeRuntimeApiFacts()

        assertTrue(facts.descriptionBuiltinApis.isEmpty())
        assertTrue(facts.descriptionBuiltinModuleApis.isEmpty())
        assertTrue(facts.descriptionScopeApis.isEmpty())
        assertTrue(facts.scriptBuiltinApis.isEmpty())
        assertTrue(facts.scriptBuiltinModuleApis.isEmpty())
        assertTrue(facts.scriptExtensionModuleApis.isEmpty())
        assertTrue(facts.scriptCallableModuleApis.isEmpty())
        assertTrue(facts.scriptInstanceApis.isEmpty())
    }

    private fun names(vararg values: String): List<XMakeApiName> =
        values.map(::XMakeApiName)
}
