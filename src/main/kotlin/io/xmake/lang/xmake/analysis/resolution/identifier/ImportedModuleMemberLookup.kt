package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.imports.lookup.ModuleInScope
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.script.modules.ModulePath

internal class ImportedModuleMemberLookup(
    private val lookup: ProjectApiCatalog
) {

    @RequiresReadLock
    fun findDeclarationElement(
        module: ModuleInScope,
        receiverPath: String,
        memberName: String
    ): PsiElement? {
        val visibleModulePath = module.visibleModulePath(receiverPath) ?: return null
        return module.localDeclaration(visibleModulePath, memberName)?.resolveDeclarationElement()
    }

    fun resolve(
        module: ModuleInScope,
        receiverPath: String,
        memberName: String,
        context: ApiLookupView
    ): ApiResolutionResult {
        val visibleModulePath = module.visibleModulePath(receiverPath)
            ?: return ApiResolutionResult.NotFound

        module.localDeclaration(visibleModulePath, memberName)?.let { _ ->
            val apiModel = module.apis.firstOrNull { api -> api.name == memberName }
                ?: localModuleExportApi(visibleModulePath, memberName)
            return ApiResolutionResult.Resolved(apiModel)
        }

        return lookup.resolveQualifiedSelector(
            QualifiedApiSelector.ModuleFunction(
                modulePath = ModulePath(visibleModulePath),
                functionName = memberName
            ),
            context
        )
    }

    private fun localModuleExportApi(visibleModulePath: String, memberName: String): ApiModel =
        ApiModel(
            fullName = "$visibleModulePath.$memberName",
            name = memberName,
            type = ApiType.ScriptApi.ExtensionModuleApi(ModulePath(visibleModulePath)),
            availability = ApiAvailability.SCRIPT_ONLY
        )
}

private fun ModuleInScope.visibleModulePath(receiverPath: String): String? {
    if (!isModuleLike) {
        return null
    }
    val suffix = receiverPath.substringAfter('.', "")
    return if (suffix.isEmpty()) {
        modulePathText
    } else {
        "$modulePathText.$suffix"
    }
}

private fun ModuleInScope.localDeclaration(visibleModulePath: String, memberName: String) =
    takeIf { it.modulePathText == visibleModulePath }
        ?.memberDeclarations
        ?.firstOrNull { declaration -> declaration.name == memberName }
