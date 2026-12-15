package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.analysis.modules.PsiModuleExport
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import io.xmake.lang.xmake.script.modules.isModuleLike

/** One imported module with every name a script reaches it through. */
data class ResolvedImportModuleView(
    val modulePath: ModulePath,
    val resolutionKey: String = modulePath.value,
    val apis: List<ApiModel>,
    val declarations: List<PsiModuleExport> = emptyList(),
    val kind: ImportedObjectKind = ImportedObjectKind.MODULE,
    val receiverBindingNames: Set<String> = emptySet(),
    val hasReturnCaptureBinding: Boolean = false
) {
    val identifier: String
        get() = modulePath.value

    val isModuleLike: Boolean
        get() = kind.isModuleLike
}
