package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.modules.ModuleExports
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ImportNameIndexesTest : TestCase() {

    fun testFirstInheritedApiWinsAcrossRepeatedAndConflictingNames() {
        val first = api("module.one.shared", "shared")
        val other = api("module.two.other", "other")
        val inherited = inheritedApisByName(
            listOf(
                resolvedBindingWithApis(listOf(first)),
                resolvedBindingWithApis(listOf(api("module.two.shared", "shared"), other)),
                resolvedBindingWithApis(listOf(api("module.one.shared", "shared"), api("module.three.shared", "shared"))),
            )
        )

        assertSame(first, inherited["shared"])
        assertEquals(listOf(first, other), inherited.values.toList())
    }

    fun testReceiverIndexSkipsAnonymousImportsAndKeepsFirstSeenNameOrder() {
        val exports = ModuleExports("module", apis = emptyList(), kind = ImportedObjectKind.MODULE)
        val latest = resolvedBinding(exports.copy(resolutionKey = "latest"), "third")
        val bindings = listOf(
            resolvedBinding(exports, "third"),
            resolvedBinding(exports, null),
            resolvedBinding(exports, "second"),
            latest,
        )
        val result = receiverBindingsByName(bindings)
        assertEquals(listOf("third", "second"), result.keys.toList())
        assertSame(latest, result["third"])
    }

    private fun resolvedBinding(exports: ModuleExports, receiverName: String?) = ResolvedImportBinding(
        binding = ImportBinding(ModulePath(exports.modulePathText), receiverName = receiverName),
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
