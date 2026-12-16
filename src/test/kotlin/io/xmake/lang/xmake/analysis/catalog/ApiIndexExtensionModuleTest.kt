package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiType

class ApiIndexExtensionModuleTest : XMakeTestCase() {

    fun testEnumeratesExtensionChildModules() {
        val lookup = project.xmakeAnalysis.catalog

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
        val lookup = project.xmakeAnalysis.catalog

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
        val lookup = project.xmakeAnalysis.catalog

        assertTrue(lookup.hasExtensionModuleOrChildren("core"))
        assertTrue(lookup.hasExtensionModuleOrChildren("core.base"))
        assertTrue(lookup.hasExtensionModuleOrChildren("core.base.json"))
        assertFalse(lookup.hasExtensionModuleOrChildren("core.base.missing"))
    }

    fun testBuiltinModulesFollowTheirDomainAndExtensionsRemainImportable() {
        val lookup = project.xmakeAnalysis.catalog
        val types = lookup.apiDeclarationModels().map { it.type }
        val description = types.filterIsInstance<ApiType.DescriptionApi.BuiltinModuleApi>()
            .map { it.modulePath.value }.toSet()
        val script = types.filterIsInstance<ApiType.ScriptApi.BuiltinModuleApi>()
            .map { it.modulePath.value }.filterNot { it.startsWith("core.") }.toSet()
        val extensions = types.filterIsInstance<ApiType.ScriptApi.ExtensionModuleApi>()
            .map { it.modulePath.value }.toSet()

        assertTrue(description.isNotEmpty())
        assertTrue(script.isNotEmpty())
        assertEquals(description, lookup.visibleBuiltinModulePaths(ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertEquals(script, lookup.visibleBuiltinModulePaths(ApiLookupView.SCRIPT_GLOBAL_ROOT))
        assertTrue("core.base.json" in extensions)
        for (path in extensions) {
            assertTrue(path, lookup.isExtensionModulePath(path))
            assertTrue(path, lookup.importableModuleApis(path).isNotEmpty())
        }
        for (module in types.filterIsInstance<ApiType.ScriptApi.CallableExtensionModule>()) {
            assertTrue(lookup.isCallableExtensionModule(module.modulePath.value))
            assertTrue(lookup.isExtensionModulePath(module.modulePath.value))
        }
    }
}
