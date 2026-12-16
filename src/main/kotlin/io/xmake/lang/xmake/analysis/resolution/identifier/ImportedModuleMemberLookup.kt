package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.ImportedModuleBinding
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.lookup.pathForReceiver
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.script.modules.ModulePath

internal class ImportedModuleMemberLookup(private val lookup: ProjectApiCatalog) {

    fun resolve(
        module: ImportedModuleBinding,
        receiverPath: String,
        memberName: String,
        context: ApiLookupView,
    ): ApiResolutionResult {
        if (!context.hasScriptScope) return ApiResolutionResult.NotFound
        val path = module.pathForReceiver(receiverPath) ?: return ApiResolutionResult.NotFound
        if (path == module.modulePath) {
            val declaration = module.memberDeclarations.firstOrNull { it.name == memberName }
            val api = module.apis.firstOrNull { it.name == memberName }
            if (api != null) return ApiResolutionResult.Resolved(api, declaration)
            if (declaration != null) {
                return ApiResolutionResult.Resolved(localModuleExportApi(module.modulePath, memberName), declaration)
            }
            if (!module.isCatalogNamespace) return ApiResolutionResult.NotFound
        }
        return lookup.resolveQualifiedSelector(QualifiedApiSelector.ModuleFunction(path, memberName), context)
    }

    private fun localModuleExportApi(path: ModulePath, name: String) =
        ApiModel(
            fullName = "$path.$name",
            name = name,
            type = ApiType.ScriptApi.ExtensionModuleApi(path),
            availability = ApiAvailability.SCRIPT_ONLY,
        )
}
