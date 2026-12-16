package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.arguments.ApiSignatures
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.imports.lookup.ModuleInScope
import io.xmake.lang.xmake.analysis.modules.ModuleExports
import io.xmake.lang.xmake.analysis.modules.PsiModuleExport
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

class ImportedModuleMemberLookupTest : XMakeTestCase() {

    fun testLocalDeclarationUsesExistingImportedApiModel() {
        val api = localApi("modules.hello", "greet").copy(xmakeApiType = "values")
        val module = moduleView(
            apis = listOf(api),
            declarations = listOf(PsiModuleExport.detached("greet")),
        )

        val result = lookup().resolve(
            module = module,
            memberName = "greet",
            context = ApiLookupView.SCRIPT_GLOBAL_ROOT,
        )

        assertEquals(api, requireNotNull(result).api)
        assertEquals("greet", result.declaration?.name)
    }

    fun testLocalDeclarationSynthesizesApiWhenImportedViewHasNoApiModel() {
        val module = moduleView(
            declarations = listOf(PsiModuleExport.detached("greet")),
        )

        val result = lookup().resolve(
            module = module,
            memberName = "greet",
            context = ApiLookupView.SCRIPT_GLOBAL_ROOT,
        )
        val api = requireNotNull(result).api

        assertEquals("greet", result.declaration?.name)
        assertEquals("modules.hello.greet", api.fullName)
        assertEquals("greet", api.name)
        assertEquals(ApiType.ScriptApi.ExtensionModuleApi(ModulePath("modules.hello")), api.type)
        assertEquals(ApiAvailability.SCRIPT_ONLY, api.availability)
    }

    fun testDeclarationWithoutAnApiDoesNotBorrowTheGlobalSignature() {
        val module = moduleView(declarations = listOf(PsiModuleExport.detached("set_kind")))
        val result = requireNotNull(lookup().resolve(module, "set_kind", ApiLookupView.SCRIPT_GLOBAL_ROOT))

        assertEquals("modules.hello.set_kind", result.api.fullName)
        assertEquals("set_kind", result.declaration?.name)
        assertNull(ApiSignatures.render(project, result.api))
    }

    fun testCallableImportDoesNotResolveMembers() {
        val module = moduleView(kind = ImportedObjectKind.CALLABLE)

        val result = lookup().resolve(
            module = module,
            memberName = "greet",
            context = ApiLookupView.SCRIPT_GLOBAL_ROOT,
        )

        assertNull(result)
    }

    fun testCatalogFallbackUsesQualifiedVisibleModulePath() {
        val module = ModuleInScope(
            exports = ModuleExports(
                modulePathText = "core.base.json",
                apis = emptyList(),
                kind = ImportedObjectKind.MODULE,
            ),
            namesInScope = setOf("json"),
        )

        val result = lookup().resolve(
            module = module,
            memberName = "encode",
            context = ApiLookupView.SCRIPT_GLOBAL_ROOT,
        )
        val api = requireNotNull(result).api

        assertEquals("core.base.json.encode", api.fullName)
        assertEquals("encode", api.name)
    }

    private fun lookup(): ImportedModuleMemberLookup =
        ImportedModuleMemberLookup(project.xmakeAnalysis.catalog)

    private fun moduleView(
        apis: List<ApiModel> = emptyList(),
        declarations: List<PsiModuleExport> = emptyList(),
        kind: ImportedObjectKind = ImportedObjectKind.MODULE,
    ): ModuleInScope =
        ModuleInScope(
            exports = ModuleExports(
                modulePathText = "modules.hello",
                apis = apis,
                memberDeclarations = declarations,
                kind = kind,
            ),
            namesInScope = setOf("hello"),
        )

    private fun localApi(modulePath: String, name: String): ApiModel =
        ApiModel(
            fullName = "$modulePath.$name",
            name = name,
            type = ApiType.ScriptApi.ExtensionModuleApi(ModulePath(modulePath)),
            availability = ApiAvailability.SCRIPT_ONLY
        )
}
