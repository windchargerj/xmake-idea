package io.xmake.lang.xmake.script.modules

import junit.framework.TestCase

class ModuleImportSpecTest : TestCase() {

    fun testDefaultsPreserveTheModulePathAndUnsetOptions() {
        val spec = ModuleImportSpec(modulePath = ModulePath("Core.Base.JSON"))

        assertEquals("Core.Base.JSON", spec.modulePath.value)
        assertNull(spec.configuredAlias)
        assertFalse(spec.anonymous)
        assertFalse(spec.inheritsApis)
        assertFalse(spec.tryImport)
        assertFalse(spec.noLocal)
        assertNull(spec.rootDir)
    }

    fun testConfiguredFactsPreserveExactTextAndDataClassEquality() {
        val spec = ModuleImportSpec(
            modulePath = ModulePath("Core.Base.JSON"),
            configuredAlias = "JSON_Alias",
            anonymous = true,
            inheritsApis = true,
            tryImport = true,
            noLocal = true,
            rootDir = "Src/ModuleRoot"
        )
        val equalSpec = ModuleImportSpec(
            modulePath = ModulePath("Core.Base.JSON"),
            configuredAlias = "JSON_Alias",
            anonymous = true,
            inheritsApis = true,
            tryImport = true,
            noLocal = true,
            rootDir = "Src/ModuleRoot"
        )

        assertEquals("Core.Base.JSON", spec.modulePath.value)
        assertEquals("JSON_Alias", spec.configuredAlias)
        assertTrue(spec.anonymous)
        assertTrue(spec.inheritsApis)
        assertTrue(spec.tryImport)
        assertTrue(spec.noLocal)
        assertEquals("Src/ModuleRoot", spec.rootDir)
        assertEquals(spec, equalSpec)
        assertEquals(spec.hashCode(), equalSpec.hashCode())
    }
}
