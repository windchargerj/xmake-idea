package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.arguments.ApiSignatures
import io.xmake.lang.xmake.analysis.identifiers.IdentifierReferenceQuery
import io.xmake.lang.xmake.analysis.imports.importsAt
import io.xmake.lang.xmake.analysis.modules.ModuleExports
import io.xmake.lang.xmake.analysis.modules.PsiModuleExport
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

class ImportedModuleMembersTest : XMakeTestCase() {

    fun testExportKeepsBothItsApiMetadataAndItsSourceDeclaration() {
        val api = ApiModel(
            fullName = "modules.hello.greet",
            name = "greet",
            type = ApiType.ScriptApi.ExtensionModuleApi(ModulePath("modules.hello")),
            availability = ApiAvailability.SCRIPT_ONLY,
            xmakeApiType = "values",
        )
        val declaration = PsiModuleExport.detached("greet")
        val module = ModuleExports(
            modulePathText = "modules.hello",
            apis = listOf(api),
            memberDeclarations = listOf(declaration),
            kind = ImportedObjectKind.MODULE,
        )

        val result = module.resolveMember("greet", project.xmakeAnalysis.catalog, ApiLookupView.SCRIPT_GLOBAL_ROOT)

        assertSame(api, requireNotNull(result).api)
        assertSame(declaration, result.declaration)
    }

    fun testLuaFunctionWithoutCatalogMetadataIsStillAScriptModuleMember() {
        val module = luaModuleWithFunction("greet")

        val result = module.resolveMember("greet", project.xmakeAnalysis.catalog, ApiLookupView.SCRIPT_GLOBAL_ROOT)
        val api = requireNotNull(result).api

        assertEquals("greet", result.declaration?.name)
        assertEquals("modules.hello.greet", api.fullName)
        assertEquals("greet", api.name)
        assertEquals(ApiType.ScriptApi.ExtensionModuleApi(ModulePath("modules.hello")), api.type)
        assertEquals(ApiAvailability.SCRIPT_ONLY, api.availability)
    }

    fun testDeclarationWithoutAnApiDoesNotBorrowTheGlobalSignature() {
        val module = luaModuleWithFunction("set_kind")
        val result = requireNotNull(
            module.resolveMember("set_kind", project.xmakeAnalysis.catalog, ApiLookupView.SCRIPT_GLOBAL_ROOT)
        )

        assertEquals("modules.hello.set_kind", result.api.fullName)
        assertEquals("set_kind", result.declaration?.name)
        assertNull(ApiSignatures.render(project, result.api))
    }

    fun testImportingOneFunctionDoesNotExposeItsSiblingFunctions() {
        code {
            file("modules/hello.lua", luaModule("greet", "farewell"))
            targetHook(body = """
                import("modules.hello.greet")
                greet.farewell()
            """)
        }.editor {
            val call = identifiers("farewell").single()
            val receiver = requireNotNull(xmakeFile.importsAt(call).resolveReceiver("greet"))
            assertEquals(ImportedObjectKind.CALLABLE, receiver.binding.kind)
            val script = ApiLookupView.SCRIPT_GLOBAL_ROOT
            assertNull(receiver.binding.resolveMember(call.name, project.xmakeAnalysis.catalog, script))
            assertNull(IdentifierReferenceQuery.resolve(call))
        }
    }

    fun testImportedNamespaceResolvesFunctionsByFullModulePath() {
        val module = ModuleExports(
            modulePathText = "core.base.json",
            apis = emptyList(),
            kind = ImportedObjectKind.MODULE,
        )

        val result = module.resolveMember("encode", project.xmakeAnalysis.catalog, ApiLookupView.SCRIPT_GLOBAL_ROOT)
        val api = requireNotNull(result).api

        assertEquals("core.base.json.encode", api.fullName)
        assertEquals("encode", api.name)
    }

    private fun luaModuleWithFunction(name: String) = ModuleExports(
        modulePathText = "modules.hello",
        apis = emptyList(),
        memberDeclarations = listOf(PsiModuleExport.detached(name)),
        kind = ImportedObjectKind.MODULE,
    )
}
