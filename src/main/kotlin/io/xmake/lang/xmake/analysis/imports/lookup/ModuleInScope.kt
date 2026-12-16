package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.modules.ModuleExports
import io.xmake.lang.xmake.analysis.modules.PsiModuleExport
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import io.xmake.lang.xmake.script.modules.isModuleLike

/** One resolved module can have several environment names and Lua assignments. */
class ModuleInScope internal constructor(
    private val exports: ModuleExports,
    val namesInScope: Set<String> = emptySet(),
    val captureNames: Set<String> = emptySet(),
) {
    val modulePath: ModulePath get() = ModulePath(exports.modulePathText)
    val modulePathText: String get() = exports.modulePathText
    val resolutionKey: String get() = exports.resolutionKey
    val apis: List<ApiModel> get() = exports.apis
    val memberDeclarations: List<PsiModuleExport> get() = exports.memberDeclarations
    val kind: ImportedObjectKind get() = exports.kind
    val isModuleLike: Boolean get() = kind.isModuleLike
    val hasReturnCapture: Boolean get() = captureNames.isNotEmpty()
}

internal fun modulesByResolutionKey(bindings: List<ResolvedImportBinding>): Map<String, ModuleInScope> =
    bindings.groupBy { it.exports.resolutionKey }.mapValues { (_, entries) ->
        ModuleInScope(
            exports = entries.first().exports,
            namesInScope = entries.mapNotNullTo(linkedSetOf()) { it.binding.receiverName },
            captureNames = entries.mapNotNullTo(linkedSetOf()) { it.binding.captureName },
        )
    }
