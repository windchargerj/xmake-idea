package io.xmake.lang.xmake.catalog.api

import junit.framework.TestCase

class XMakeApiCatalogTest : TestCase() {

    fun testCanonicalEqualityIgnoresRawOrderAndIdenticalDuplicates() {
        val first = XMakeApiCatalog.from(
            XMakeRuntimeApiFacts(descriptionScopeApis = names("b", "a", "b")),
        )
        val equivalent = XMakeApiCatalog.from(
            XMakeRuntimeApiFacts(descriptionScopeApis = names("a", "b")),
        )

        assertEquals(first, equivalent)
        assertEquals(first.hashCode(), equivalent.hashCode())
        assertEquals(names("a", "b"), first.descriptionScopeApis)
    }

    fun testCanonicalizationKeepsExportFamiliesIndependent() {
        val catalog = XMakeApiCatalog.from(
            XMakeRuntimeApiFacts(
                descriptionBuiltinApis = names("same"),
                descriptionBuiltinModuleApis = names("same"),
                descriptionScopeApis = names("same"),
                scriptBuiltinApis = names("same"),
                scriptBuiltinModuleApis = names("same"),
                scriptExtensionModuleApis = names("same"),
                scriptCallableModuleApis = names("same"),
                scriptInstanceApis = names("same"),
            ),
        )

        assertEquals(names("same"), catalog.descriptionBuiltinApis)
        assertEquals(names("same"), catalog.descriptionBuiltinModuleApis)
        assertEquals(names("same"), catalog.descriptionScopeApis)
        assertEquals(names("same"), catalog.scriptBuiltinApis)
        assertEquals(names("same"), catalog.scriptBuiltinModuleApis)
        assertEquals(names("same"), catalog.scriptExtensionModuleApis)
        assertEquals(names("same"), catalog.scriptCallableModuleApis)
        assertEquals(names("same"), catalog.scriptInstanceApis)
    }

    fun testCallableModulesAloneCountAsKnownApisWithoutCreatingParentFunctions() {
        val modules = names("target.action.install", "core.base.bytes", "core.base.bytes")
        val catalog = XMakeApiCatalog.from(XMakeRuntimeApiFacts(scriptCallableModuleApis = modules))

        assertTrue(catalog.knowsAnyApi)
        assertEquals(names("core.base.bytes", "target.action.install"), catalog.scriptCallableModuleApis)
        assertTrue(catalog.scriptExtensionModuleApis.isEmpty())
    }

    fun testCanonicalizationPreservesExactCaseBlankAndUnparsedNames() {
        val catalog = XMakeApiCatalog.from(
            XMakeRuntimeApiFacts(
                scriptExtensionModuleApis = names("module.member", "Module.Member", ""),
            ),
        )

        assertEquals(names("", "Module.Member", "module.member"), catalog.scriptExtensionModuleApis)
    }

    fun testGetterDoesNotExposeMutableCatalogState() {
        val catalog = XMakeApiCatalog.from(
            XMakeRuntimeApiFacts(scriptBuiltinApis = names("first", "second")),
        )
        val exposed = catalog.scriptBuiltinApis
        try {
            (exposed as MutableList<XMakeApiName>) += XMakeApiName("third")
        } catch (_: UnsupportedOperationException) {
            // An immutable returned copy is also acceptable.
        }

        assertEquals(names("first", "second"), catalog.scriptBuiltinApis)
    }

    fun testEmptyRawFactsProduceAnEmptyCatalogPayload() {
        val catalog = XMakeApiCatalog.from(XMakeRuntimeApiFacts())

        assertTrue(catalog.descriptionBuiltinApis.isEmpty())
        assertTrue(catalog.descriptionBuiltinModuleApis.isEmpty())
        assertTrue(catalog.descriptionScopeApis.isEmpty())
        assertTrue(catalog.scriptBuiltinApis.isEmpty())
        assertTrue(catalog.scriptBuiltinModuleApis.isEmpty())
        assertTrue(catalog.scriptExtensionModuleApis.isEmpty())
        assertTrue(catalog.scriptCallableModuleApis.isEmpty())
        assertFalse(catalog.knowsAnyApi)
        assertTrue(catalog.scriptInstanceApis.isEmpty())
    }

    private fun names(vararg values: String): List<XMakeApiName> =
        values.map(::XMakeApiName)
}
