package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.imports.importsAt
import io.xmake.lang.xmake.analysis.modules.ModuleExports
import io.xmake.lang.xmake.analysis.modules.PsiModuleExport
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

class ModuleInScopeTest : XMakeTestCase() {

    fun testNativeModuleKeepsExportsAndBindingNames() {
        val api = ApiModel(
            fullName = "native.module.open",
            name = "open",
            type = ApiType.ScriptApi.ExtensionModuleApi(ModulePath("native.module")),
            availability = ApiAvailability.SCRIPT_ONLY,
        )
        val declaration = PsiModuleExport.detached(
            name = "open",
            declarationOffset = 7,
            declarationText = "open",
        )
        val exports = ModuleExports(
            modulePathText = "native.module",
            resolutionKey = "custom-source",
            apis = listOf(api),
            memberDeclarations = listOf(declaration),
            kind = ImportedObjectKind.NATIVE_SHARED,
        )
        val view = ModuleInScope(
            exports = exports,
            namesInScope = setOf("receiverAlias", "secondaryReceiver"),
            captureNames = setOf("localModule"),
        )

        assertEquals(ModulePath("native.module"), view.modulePath)
        assertEquals(exports.resolutionKey, view.resolutionKey)
        assertEquals(listOf(api), view.apis)
        assertEquals(listOf(declaration), view.memberDeclarations)
        assertEquals(ImportedObjectKind.NATIVE_SHARED, view.kind)
        assertEquals(setOf("localModule"), view.captureNames)
        assertTrue(view.hasReturnCapture)
        assertEquals("native.module", view.modulePathText)
        assertEquals(setOf("receiverAlias", "secondaryReceiver"), view.namesInScope)
        assertTrue(view.isModuleLike)
    }

    fun testModuleWithoutBindingsKeepsTheDefaultExportIdentity() {
        val exports = ModuleExports(
            modulePathText = "core.base.json",
            apis = emptyList(),
            kind = ImportedObjectKind.MODULE,
        )
        val view = ModuleInScope(exports)

        assertEquals(exports.resolutionKey, view.resolutionKey)
        assertTrue(view.memberDeclarations.isEmpty())
        assertEquals(ImportedObjectKind.MODULE, view.kind)
        assertTrue(view.namesInScope.isEmpty())
        assertFalse(view.hasReturnCapture)
        assertTrue(view.isModuleLike)
    }

    fun testReceiverCaptureAndAnonymousImportShareTheSameModule() {
        code {
            file("modules/json.lua", luaModule("open"))
            targetHook(
                body = """
                    import("modules.json", {alias = "legacy"})
                    local json = import("modules.json", {anonymous = true})
                    import("modules.json", {anonymous = true})
                """
            )
        }.editor {
            imports().importsExactly("modules.json")
                .visibleName("legacy").fromImport("modules.json")
                .visibleName("json").isCaptureOnlyFrom("modules.json")
            val module = xmakeFile.importsAt().importedModules.single()
            assertEquals("modules.json", module.modulePath.value)
            assertEquals(listOf("open"), module.memberDeclarations.map { it.name })
            assertEquals(ImportedObjectKind.MODULE, module.kind)
            assertEquals(setOf("legacy"), module.namesInScope)
            assertEquals(setOf("json"), module.captureNames)
            assertTrue(module.hasReturnCapture)
        }
    }

    fun testAnonymousImportWithoutCaptureHasNoNames() {
        code {
            targetHook(body = """import("core.base.json", {anonymous = true})""")
        }.editor {
            imports().visibleName("json").isNotVisible()
                .importedModule("core.base.json").hasNoReceiverNames()
            val module = xmakeFile.importsAt().importedModules.single()
            assertFalse(module.hasReturnCapture)
        }
    }
}
