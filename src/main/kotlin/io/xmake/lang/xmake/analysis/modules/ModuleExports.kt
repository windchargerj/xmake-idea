package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.modules.ImportedObjectKind

/** APIs and source declarations for a resolved path, independent of names in the importing script. */
internal data class ModuleExports(
    val modulePathText: String,
    val resolutionKey: String = modulePathText,
    val apis: List<ApiModel>,
    val memberDeclarations: List<PsiModuleExport> = emptyList(),
    val kind: ImportedObjectKind
)
