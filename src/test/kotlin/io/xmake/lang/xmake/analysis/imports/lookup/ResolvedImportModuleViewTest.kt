package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.modules.PsiModuleExport
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ResolvedImportModuleViewTest : TestCase() {

    fun testFlatViewPreservesDistinctValuesAndDerivedProperties() {
        val declaration = PsiModuleExport.detached(
            name = "open",
            declarationOffset = 7,
            declarationText = "open",
        )
        val view = ResolvedImportModuleView(
            modulePath = ModulePath("native.module"),
            resolutionKey = "resolved|native.module|custom",
            apis = emptyList(),
            declarations = listOf(declaration),
            kind = ImportedObjectKind.NATIVE_SHARED,
            receiverBindingNames = setOf("receiverAlias", "secondaryReceiver"),
            hasReturnCaptureBinding = true,
        )

        assertEquals(ModulePath("native.module"), view.modulePath)
        assertEquals("resolved|native.module|custom", view.resolutionKey)
        assertEquals(listOf(declaration), view.declarations)
        assertEquals(ImportedObjectKind.NATIVE_SHARED, view.kind)
        assertTrue(view.hasReturnCaptureBinding)
        assertEquals("native.module", view.identifier)
        assertEquals(setOf("receiverAlias", "secondaryReceiver"), view.receiverBindingNames)
        assertTrue(view.isModuleLike)
    }

    fun testDefaultsRemainDerivedFromModulePath() {
        val view = ResolvedImportModuleView(
            modulePath = ModulePath("core.base.json"),
            apis = emptyList(),
        )

        assertEquals("core.base.json", view.resolutionKey)
        assertTrue(view.declarations.isEmpty())
        assertEquals(ImportedObjectKind.MODULE, view.kind)
        assertTrue(view.receiverBindingNames.isEmpty())
        assertFalse(view.hasReturnCaptureBinding)
        assertTrue(view.isModuleLike)
    }
}
