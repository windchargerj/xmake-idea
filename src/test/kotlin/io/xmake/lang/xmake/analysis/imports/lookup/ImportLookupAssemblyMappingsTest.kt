package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.modules.PsiModuleExport
import io.xmake.lang.xmake.analysis.modules.ModuleExports
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ImportLookupAssemblyMappingsTest : TestCase() {

    fun testInheritedApiProjectionPreservesPrimaryShadowedAndConflictOrder() {
        val primary = api("module.one.shared", "shared")
        val shadowed = api("module.one.shared", "shared")
        val conflict = api("module.two.shared", "shared")
        val laterConflict = api("module.three.shared", "shared")
        val result = inheritedApiExposuresByName(
            listOf(
                resolvedBindingWithApis(listOf(primary, conflict, shadowed, laterConflict)),
            )
        )

        val exposure = requireNotNull(result["shared"])
        assertSame(primary, exposure.primary)
        assertEquals(listOf(shadowed), exposure.shadowed)
        assertEquals(listOf(conflict, laterConflict), exposure.conflicts)
    }

    fun testMapValuesNotNullKeepsSourceOrderAndDropsNullResults() {
        val result = linkedMapOf("third" to 4, "first" to 1, "second" to 2, "last" to 3)
            .mapValuesNotNull { (key, value) -> if (value % 2 == 0) "$key:$value" else null }

        assertEquals(listOf("third" to "third:4", "second" to "second:2"), result.toList())
    }

    fun testMergeImportedModulesGroupsByResolutionKeyAndCollectsBindingNames() {
        val declaration = PsiModuleExport.detached("open", 7, "open")
        val exports = ModuleExports(
            modulePathText = "core.base.json",
            resolutionKey = "indexed|core.base.json",
            apis = emptyList(),
            memberDeclarations = listOf(declaration),
            kind = ImportedObjectKind.MODULE,
        )
        val bindings = listOf(
            resolvedBinding(exports = exports, bindingName = "legacy"),
            resolvedBinding(exports = exports, bindingName = "json", isReturnCapture = true),
            resolvedBinding(exports = exports, bindingName = null),
        )

        val result = modulesByResolutionKey(bindings)
        val module = requireNotNull(result[exports.resolutionKey])

        assertEquals(setOf(exports.resolutionKey), result.keys)
        assertEquals("core.base.json", module.modulePath.value)
        assertEquals("indexed|core.base.json", module.resolutionKey)
        assertEquals(listOf(declaration), module.memberDeclarations)
        assertEquals(ImportedObjectKind.MODULE, module.kind)
        assertEquals(setOf("legacy", "json"), module.namesInScope)
        assertTrue(module.hasReturnCapture)
    }

    fun testMergedModuleDefaultsKeepOmittedSetsEmpty() {
        val exports = ModuleExports(
            modulePathText = "core.base.json",
            apis = emptyList(),
            kind = ImportedObjectKind.MODULE,
        )

        val module = requireNotNull(modulesByResolutionKey(listOf(resolvedBinding(exports, bindingName = null))).values.single())

        assertTrue(module.namesInScope.isEmpty())
        assertFalse(module.hasReturnCapture)
    }

    private fun resolvedBinding(
        exports: ModuleExports,
        bindingName: String?,
        isReturnCapture: Boolean = false,
    ): ResolvedImportBinding = ResolvedImportBinding(
        binding = ImportBinding(
            modulePath = ModulePath(exports.modulePathText),
            bindingName = bindingName,
            isReturnCapture = isReturnCapture,
        ),
        exports = exports,
        importCallPointer = null,
    )

    private fun resolvedBindingWithApis(apis: List<ApiModel>): ResolvedImportBinding = ResolvedImportBinding(
        binding = ImportBinding(
            modulePath = ModulePath("module"),
            inheritsApis = true,
        ),
        exports = ModuleExports(
            modulePathText = "module",
            resolutionKey = "indexed|module",
            apis = apis,
            kind = ImportedObjectKind.MODULE,
        ),
        importCallPointer = null,
    )

    private fun api(fullName: String, name: String): ApiModel = ApiModel(
        fullName = fullName,
        name = name,
        type = ApiType.ScriptApi.TopLevelApi,
        availability = ApiAvailability.SCRIPT_ONLY,
    )
}
