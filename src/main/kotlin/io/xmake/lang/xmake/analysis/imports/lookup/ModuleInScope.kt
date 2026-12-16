package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.modules.ModuleExports
import io.xmake.lang.xmake.analysis.modules.PsiModuleExport
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import io.xmake.lang.xmake.script.modules.isModuleLike

/**
 * Names contributed by imports of the same resolved module. A path can refer to different files
 * under different search roots. Only the unqualified lookup includes assignment names.
 */
data class ModuleInScope(
    val modulePath: ModulePath,
    val resolutionKey: String = modulePath.value,
    val apis: List<ApiModel>,
    val memberDeclarations: List<PsiModuleExport> = emptyList(),
    val kind: ImportedObjectKind = ImportedObjectKind.MODULE,
    val namesInScope: Set<String> = emptySet(),
    val hasReturnCapture: Boolean = false
) {
    val modulePathText: String
        get() = modulePath.value

    val isModuleLike: Boolean
        get() = kind.isModuleLike
}

internal fun modulesByResolutionKey(bindings: List<ResolvedImportBinding>): Map<String, ModuleInScope> =
    bindings
        .groupBy { it.exports.resolutionKey }
        .mapValues { (_, entries) ->
            entries.first().exports.inScope(entries.map { it.binding })
        }

private fun ModuleExports.inScope(bindings: List<ImportBinding>): ModuleInScope {
    return ModuleInScope(
        modulePath = ModulePath(modulePathText),
        apis = apis,
        memberDeclarations = memberDeclarations,
        kind = kind,
        namesInScope = bindings.mapNotNull { it.bindingName }.toSet(),
        hasReturnCapture = bindings.any { it.isReturnCapture },
        resolutionKey = resolutionKey
    )
}
