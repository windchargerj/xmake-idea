package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.XMakeTestData
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.buildProjectApiIndex
import io.xmake.lang.xmake.script.modules.ModulePath
import io.xmake.project.language.XMakeApis
import junit.framework.TestCase

class ApiIndexExtensionModuleTest : TestCase() {

    fun testEnumeratesExtensionChildModules() {
        val lookup = buildProjectApiIndex(XMakeTestData.apis())

        assertTrue("base" in lookup.extensionChildModules("core"))
        assertTrue("json" in lookup.extensionChildModules("core.base"))
        assertFalse("json" in lookup.extensionChildModules("core.base.json"))
        assertEquals(
            setOf("decode", "encode", "loadfile", "savefile", "mark_as_array", "is_marked_as_array"),
            lookup.importableModuleApis("core.base.json").map { it.name }.toSet(),
        )
    }

    fun testCallableModuleIsAModulePathNotAFunctionOfItsParent() {
        val lookup = buildProjectApiIndex(
            XMakeApis(
                scriptExtensionModuleApis = listOf("core.base.json.encode"),
                scriptCallableModuleApis = listOf("core.base.bytes", "target.action.install"),
            )
        )
        val script = ApiLookupView.SCRIPT_GLOBAL_ROOT

        assertTrue(lookup.isCallableExtensionModule("core.base.bytes"))
        assertTrue(lookup.isExtensionModulePath("core.base.bytes"))
        assertEquals(setOf("bytes", "json"), lookup.extensionChildModules("core.base").toSet())
        assertEquals(
            listOf("core.base.json.encode"),
            lookup.moduleFunctions(ModulePath("core.base.json"), script).map { it.fullName },
        )
        assertTrue(lookup.moduleFunctions(ModulePath("core.base"), script).isEmpty())
        assertTrue(lookup.moduleFunctions(ModulePath("target.action"), script).isEmpty())
    }

    fun testDetectsExtensionModuleOrChildren() {
        val lookup = buildProjectApiIndex(XMakeTestData.apis())

        assertTrue(lookup.hasExtensionModuleOrChildren("core"))
        assertTrue(lookup.hasExtensionModuleOrChildren("core.base"))
        assertTrue(lookup.hasExtensionModuleOrChildren("core.base.json"))
        assertFalse(lookup.hasExtensionModuleOrChildren("core.base.missing"))
    }

    fun testBuiltinModulesFollowTheirDomainAndExtensionsRemainImportable() {
        val apis = XMakeTestData.apis()
        val lookup = buildProjectApiIndex(apis)
        val description = apis.descriptionBuiltinModuleApis.map { it.substringBefore('.') }.toSet()
        val script = apis.scriptBuiltinModuleApis.map { it.substringBefore('.') }.toSet()

        assertTrue(description.isNotEmpty())
        assertTrue(script.isNotEmpty())
        assertEquals(description, lookup.visibleBuiltinModulePaths(ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertEquals(script, lookup.visibleBuiltinModulePaths(ApiLookupView.SCRIPT_GLOBAL_ROOT))

        val extensions = apis.scriptExtensionModuleApis.groupBy { it.substringBeforeLast('.') }
        assertTrue("core.base.json" in extensions)
        for ((path, exports) in extensions) {
            assertTrue(path, lookup.isExtensionModulePath(path))
            val imported = lookup.importableModuleApis(path).map { it.fullName }.toSet()
            assertEquals("Missing exports of $path", emptySet<String>(), exports.toSet() - imported)
        }
        for (path in apis.scriptCallableModuleApis) {
            assertTrue(path, lookup.isCallableExtensionModule(path))
            assertTrue(path, lookup.isExtensionModulePath(path))
        }
    }
}
