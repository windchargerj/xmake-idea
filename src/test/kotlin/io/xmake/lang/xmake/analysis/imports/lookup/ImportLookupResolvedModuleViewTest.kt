package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.catalog.testProjectApiIndex
import io.xmake.lang.xmake.analysis.modules.PsiModuleExport
import io.xmake.lang.xmake.analysis.modules.findIndexedResolvedImportedModuleExports
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

/**
 * Central import lookup view coverage for resolved imported-module views.
 *
 * These tests protect the editor-facing lookup/read surface. They do not define
 * official xmake module visibility semantics.
 */
class ImportLookupResolvedModuleViewTest : XMakeTestCase() {

    fun testCentralImportLookupReturnsResolvedImportModuleViews() {
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        )

        val identifier = jsonIdentifier(file)

        val lookup = project.testProjectApiIndex()
        val importView = project.testImportLookup().viewAt(file, identifier)
        val fileModules: List<ResolvedImportModuleView> = importView.importedModules
        val importedModule: ResolvedImportModuleView? = importView.resolveUnqualifiedBindingDestinations("json")?.primary?.module
        val indexedExports = lookup.findIndexedResolvedImportedModuleExports("core.base.json")

        assertEquals("core.base.json", importedModule?.identifier)
        assertEquals(listOf("core.base.json"), fileModules.map { it.identifier })
        assertEquals("core.base.json", importedModule?.identifier)
        assertEquals("core.base.json", indexedExports?.identifier)
    }

    fun testLocalResolvedImportModuleViewCarriesDeclarations() {
        myFixture.addFileToProject(
            "modules/hello_decl.lua",
            """
            function greet()
            end
            """.trimIndent()
        )
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("modules.hello_decl")
                    hello_decl.greet()
                end)
            target_end()
            """.trimIndent()
        )

        val imported = project.testImportLookup().findReceiverModule(file, "hello_decl")

        assertNotNull(imported)
        assertEquals(listOf("greet"), imported?.declarations?.map { it.name })
        assertNotNull(imported?.declarations?.singleOrNull()?.declarationOffset)
        assertEquals("greet", imported?.declarations?.singleOrNull()?.declarationText)
    }

    fun testResolvedImportModuleViewPreservesDistinctFlattenedValues() {
        val modulePath = ModulePath("native.module")
        val api = ApiModel(
            fullName = "native.module.open",
            name = "open",
            type = ApiType.ScriptApi.ExtensionModuleApi(modulePath),
            availability = ApiAvailability.SCRIPT_ONLY
        )
        val declaration = PsiModuleExport.detached(
            name = "open",
            declarationOffset = 7,
            declarationText = "open"
        )

        val view = ResolvedImportModuleView(
            modulePath = modulePath,
            apis = listOf(api),
            declarations = listOf(declaration),
            kind = ImportedObjectKind.NATIVE_SHARED,
            receiverBindingNames = setOf("receiverAlias", "secondaryReceiver"),
            hasReturnCaptureBinding = true,
            resolutionKey = "resolved|native.module|custom"
        )

        assertEquals(modulePath, view.modulePath)
        assertEquals(listOf(api), view.apis)
        assertEquals(listOf(declaration), view.declarations)
        assertEquals(ImportedObjectKind.NATIVE_SHARED, view.kind)
        assertTrue(view.hasReturnCaptureBinding)
        assertEquals("resolved|native.module|custom", view.resolutionKey)
        assertEquals("native.module", view.identifier)
        assertEquals(setOf("receiverAlias", "secondaryReceiver"), view.receiverBindingNames)
        assertTrue(view.isModuleLike)
    }

    private fun jsonIdentifier(file: XMakeFile): LuaIdentifier =
        PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
            .filter { it.text == "json" }
            .sortedBy { it.textOffset }
            .first()
}
