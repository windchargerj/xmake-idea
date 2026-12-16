package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.xmake.analysis.lookup.ImportedModuleBinding
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

/** APIs and source declarations for a resolved path, independent of names in the importing script. */
internal data class ModuleExports(
    val modulePathText: String,
    val resolutionKey: String = modulePathText,
    override val apis: List<ApiModel>,
    override val memberDeclarations: List<PsiModuleExport> = emptyList(),
    override val kind: ImportedObjectKind,
    val fileSource: ModuleFileSource? = null,
) : ImportedModuleBinding {
    override val modulePath: ModulePath get() = ModulePath(modulePathText)
    override val isLocal: Boolean get() = fileSource == ModuleFileSource.LOCAL
    override val isCatalogNamespace: Boolean
        get() = fileSource == null && kind == ImportedObjectKind.MODULE && apis.isEmpty() && memberDeclarations.isEmpty()
}
