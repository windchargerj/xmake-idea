package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.modules.PsiModuleExport
import io.xmake.lang.xmake.analysis.modules.ResolvedImportedModuleExports
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ImportLookupAssemblyMappingsTest : TestCase() {

    fun testInheritedApiProjectionPreservesPrimaryShadowedAndConflictOrder() {
        val primary = api("module.one", "shared")
        val shadowed = api("module.one", "shared")
        val conflict = api("module.two", "shared")
        val result = inheritedApiExposuresByName(
            listOf(
                resolvedBindingWithApis(listOf(primary, shadowed, conflict)),
            )
        )

        val exposure = requireNotNull(result["shared"])
        assertSame(primary, exposure.primary)
        assertEquals(listOf(shadowed), exposure.shadowed)
        assertEquals(listOf(conflict), exposure.conflicts)
    }

    fun testMapValuesNotNullKeepsSourceOrderAndDropsNullResults() {
        val result = linkedMapOf("first" to 1, "second" to 2, "third" to 3)
            .mapValuesNotNull { (key, value) -> if (value % 2 == 0) "$key:$value" else null }

        assertEquals(linkedMapOf("second" to "second:2"), result)
    }

    fun testMergeImportedModulesGroupsByResolutionKeyAndCollectsBindingNames() {
        val declaration = PsiModuleExport.detached("open", 7, "open")
        val exports = ResolvedImportedModuleExports(
            identifier = "core.base.json",
            resolutionKey = "indexed|core.base.json",
            apis = emptyList(),
            declarations = listOf(declaration),
            kind = ImportedObjectKind.MODULE,
        )
        val bindings = listOf(
            resolvedBinding(exports = exports, bindingName = "legacy"),
            resolvedBinding(exports = exports, bindingName = "json", isReturnCapture = true),
            resolvedBinding(exports = exports, bindingName = null),
        )

        val result = mergeImportedModules(bindings)
        val module = requireNotNull(result[exports.resolutionKey])

        assertEquals(setOf(exports.resolutionKey), result.keys)
        assertEquals("core.base.json", module.modulePath.value)
        assertEquals("indexed|core.base.json", module.resolutionKey)
        assertEquals(listOf(declaration), module.declarations)
        assertEquals(ImportedObjectKind.MODULE, module.kind)
        assertEquals(setOf("legacy", "json"), module.receiverBindingNames)
        assertTrue(module.hasReturnCaptureBinding)
    }

    fun testMergedModuleDefaultsKeepOmittedSetsEmpty() {
        val exports = ResolvedImportedModuleExports(
            identifier = "core.base.json",
            apis = emptyList(),
            kind = ImportedObjectKind.MODULE,
        )

        val module = requireNotNull(mergeImportedModules(listOf(resolvedBinding(exports, bindingName = null))).values.single())

        assertTrue(module.receiverBindingNames.isEmpty())
        assertFalse(module.hasReturnCaptureBinding)
    }

    private fun resolvedBinding(
        exports: ResolvedImportedModuleExports,
        bindingName: String?,
        isReturnCapture: Boolean = false,
    ): ResolvedImportBinding = ResolvedImportBinding(
        binding = ImportBinding(
            modulePath = ModulePath(exports.identifier),
            bindingName = bindingName,
            isReturnCapture = isReturnCapture,
        ),
        exports = exports,
        declarationPointer = null,
    )

    private fun resolvedBindingWithApis(apis: List<ApiModel>): ResolvedImportBinding = ResolvedImportBinding(
        binding = ImportBinding(
            modulePath = ModulePath("module"),
            inheritsApis = true,
        ),
        exports = ResolvedImportedModuleExports(
            identifier = "module",
            resolutionKey = "indexed|module",
            apis = apis,
            kind = ImportedObjectKind.MODULE,
        ),
        declarationPointer = null,
    )

    private fun api(fullName: String, name: String): ApiModel = ApiModel(
        fullName = fullName,
        name = name,
        type = ApiType.ScriptApi.TopLevelApi,
        availability = ApiAvailability.SCRIPT_ONLY,
    )
}
