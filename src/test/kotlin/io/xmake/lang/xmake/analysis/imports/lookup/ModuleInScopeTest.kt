package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.modules.ModuleExports
import io.xmake.lang.xmake.analysis.modules.PsiModuleExport
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ModuleInScopeTest : TestCase() {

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
        val view = ModuleInScope(
            exports = ModuleExports(
                modulePathText = "native.module",
                resolutionKey = "resolved|native.module|custom",
                apis = listOf(api),
                memberDeclarations = listOf(declaration),
                kind = ImportedObjectKind.NATIVE_SHARED,
            ),
            namesInScope = setOf("receiverAlias", "secondaryReceiver"),
            captureNames = setOf("localModule"),
        )

        assertEquals(ModulePath("native.module"), view.modulePath)
        assertEquals("resolved|native.module|custom", view.resolutionKey)
        assertEquals(listOf(api), view.apis)
        assertEquals(listOf(declaration), view.memberDeclarations)
        assertEquals(ImportedObjectKind.NATIVE_SHARED, view.kind)
        assertTrue(view.hasReturnCapture)
        assertEquals("native.module", view.modulePathText)
        assertEquals(setOf("receiverAlias", "secondaryReceiver"), view.namesInScope)
        assertTrue(view.isModuleLike)
    }

    fun testDefaultsRemainDerivedFromModulePath() {
        val view = ModuleInScope(
            exports = ModuleExports(
                modulePathText = "core.base.json",
                apis = emptyList(),
                kind = ImportedObjectKind.MODULE,
            ),
        )

        assertEquals("core.base.json", view.resolutionKey)
        assertTrue(view.memberDeclarations.isEmpty())
        assertEquals(ImportedObjectKind.MODULE, view.kind)
        assertTrue(view.namesInScope.isEmpty())
        assertFalse(view.hasReturnCapture)
        assertTrue(view.isModuleLike)
    }

    fun testBindingsWithTheSameResolutionKeyShareOneModule() {
        val declaration = PsiModuleExport.detached("open", 7, "open")
        val exports = ModuleExports(
            modulePathText = "core.base.json",
            resolutionKey = "indexed|core.base.json",
            apis = emptyList(),
            memberDeclarations = listOf(declaration),
            kind = ImportedObjectKind.MODULE,
        )
        val bindings = listOf(
            resolvedBinding(exports = exports, receiverName = "legacy"),
            resolvedBinding(exports = exports, receiverName = null, captureName = "json"),
            resolvedBinding(exports = exports, receiverName = null),
        )

        val result = modulesByResolutionKey(bindings)
        val module = requireNotNull(result[exports.resolutionKey])

        assertEquals(setOf(exports.resolutionKey), result.keys)
        assertEquals("core.base.json", module.modulePath.value)
        assertEquals("indexed|core.base.json", module.resolutionKey)
        assertEquals(listOf(declaration), module.memberDeclarations)
        assertEquals(ImportedObjectKind.MODULE, module.kind)
        assertEquals(setOf("legacy"), module.namesInScope)
        assertEquals(setOf("json"), module.captureNames)
        assertTrue(module.hasReturnCapture)
    }

    fun testAnonymousImportWithoutCaptureHasNoNames() {
        val exports = ModuleExports(
            modulePathText = "core.base.json",
            apis = emptyList(),
            kind = ImportedObjectKind.MODULE,
        )

        val module = requireNotNull(modulesByResolutionKey(listOf(resolvedBinding(exports, receiverName = null))).values.single())

        assertTrue(module.namesInScope.isEmpty())
        assertFalse(module.hasReturnCapture)
    }

    private fun resolvedBinding(
        exports: ModuleExports,
        receiverName: String?,
        captureName: String? = null,
    ): ResolvedImportBinding = ResolvedImportBinding(
        binding = ImportBinding(
            modulePath = ModulePath(exports.modulePathText),
            receiverName = receiverName,
            captureName = captureName,
        ),
        exports = exports,
        importCallPointer = null,
    )
}
