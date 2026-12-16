package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.lookup.ImportedModuleBinding
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.lookup.ResolvedApi
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.modules.isModuleLike

internal class ImportedModuleMemberLookup(private val lookup: ProjectApiCatalog) {

    fun resolve(
        module: ImportedModuleBinding,
        memberName: String,
        context: ApiLookupView,
    ): ResolvedApi? {
        if (!context.hasScriptScope || !module.kind.isModuleLike) return null
        val declaration = module.memberDeclarations.firstOrNull { it.name == memberName }
        val api = module.apis.firstOrNull { it.name == memberName }
        if (api != null) return ResolvedApi(api, declaration)
        if (declaration != null) return ResolvedApi(ApiModel.luaModuleExport(module.modulePath, memberName), declaration)
        if (!module.isCatalogNamespace) return null

        val selector = QualifiedApiSelector.ModuleFunction(module.modulePath, memberName)
        return lookup.resolveQualifiedSelector(selector, context)?.let { ResolvedApi(it) }
    }
}
