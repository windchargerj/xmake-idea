package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.modules.ImportedObjectKind

internal data class ResolvedImportedModuleExports(
    val identifier: String,
    val resolutionKey: String = identifier,
    val apis: List<ApiModel>,
    val declarations: List<PsiModuleExport> = emptyList(),
    val kind: ImportedObjectKind
)
