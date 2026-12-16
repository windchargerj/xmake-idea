package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.modules.PsiModuleExport
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ResolvedImportModuleViewTest : TestCase() {

    fun testFlatViewPreservesDistinctValuesAndDerivedProperties() {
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
            modulePath = ModulePath("native.module"),
            resolutionKey = "resolved|native.module|custom",
            apis = listOf(api),
            memberDeclarations = listOf(declaration),
            kind = ImportedObjectKind.NATIVE_SHARED,
            namesInScope = setOf("receiverAlias", "secondaryReceiver"),
            hasReturnCapture = true,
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
            modulePath = ModulePath("core.base.json"),
            apis = emptyList(),
        )

        assertEquals("core.base.json", view.resolutionKey)
        assertTrue(view.memberDeclarations.isEmpty())
        assertEquals(ImportedObjectKind.MODULE, view.kind)
        assertTrue(view.namesInScope.isEmpty())
        assertFalse(view.hasReturnCapture)
        assertTrue(view.isModuleLike)
    }
}
