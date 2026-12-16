package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView

class ApiIndexExtensionModuleTest : XMakeTestCase() {

    fun testEnumeratesExtensionChildModules() {
        val lookup = project.testProjectApiIndex()

        assertTrue(lookup.extensionChildModules("core").contains("base"))
        assertTrue(lookup.extensionChildModules("core.base").contains("json"))
        assertFalse(lookup.extensionChildModules("core.base.json").contains("json"))
        assertTrue(
            lookup.importableModuleApis("core.base.json")
                .map { it.name }
                .toSet()
                .containsAll(setOf("decode", "encode", "loadfile", "savefile", "mark_as_array", "is_marked_as_array"))
        )
    }

    fun testCallableModuleIsAModulePathNotAFunctionOfItsParent() {
        publishXMakeApis(
            io.xmake.project.language.XMakeApis(
                scriptExtensionModuleApis = listOf("core.base.json.encode"),
                scriptCallableModuleApis = listOf("core.base.bytes", "target.action.install"),
            )
        )
        val lookup = project.testProjectApiIndex()

        assertTrue(lookup.isCallableExtensionModule("core.base.bytes"))
        assertTrue(lookup.isExtensionModulePath("core.base.bytes"))
        assertTrue(lookup.extensionChildModules("core.base").containsAll(listOf("bytes", "json")))
        assertTrue(
            lookup.moduleFunctions("core.base.json", ApiLookupView.SCRIPT_GLOBAL_ROOT)
                .map { it.fullName } == listOf("core.base.json.encode")
        )
        assertTrue(lookup.moduleFunctions("core.base", ApiLookupView.SCRIPT_GLOBAL_ROOT).isEmpty())
        assertTrue(
            lookup.moduleFunctions("target.action", ApiLookupView.SCRIPT_GLOBAL_ROOT)
                .none { it.name == "install" }
        )
    }

    fun testDetectsExtensionModuleOrChildren() {
        val lookup = project.testProjectApiIndex()

        assertTrue(lookup.hasExtensionModuleOrChildren("core"))
        assertTrue(lookup.hasExtensionModuleOrChildren("core.base"))
        assertTrue(lookup.hasExtensionModuleOrChildren("core.base.json"))
        assertFalse(lookup.hasExtensionModuleOrChildren("core.base.missing"))
    }

    fun testSplitsModulePathViewsBySemanticBucket() {
        val lookup = project.testProjectApiIndex()

        assertTrue("core.base.json" in lookup.extensionModulePaths())
        assertTrue(lookup.descriptionBuiltinModulePaths().isNotEmpty())
        assertTrue(lookup.scriptBuiltinModulePaths().isNotEmpty())
        assertEquals(
            lookup.descriptionBuiltinModulePaths(),
            lookup.visibleBuiltinModulePaths(ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
        )
        assertEquals(
            lookup.scriptBuiltinModulePaths(),
            lookup.visibleBuiltinModulePaths(ApiLookupView.SCRIPT_GLOBAL_ROOT)
        )
        assertTrue(lookup.indexedModulePaths().containsAll(lookup.descriptionBuiltinModulePaths()))
        assertTrue(lookup.indexedModulePaths().containsAll(lookup.scriptBuiltinModulePaths()))
        assertTrue(lookup.indexedModulePaths().containsAll(lookup.extensionModulePaths()))
    }
}
