package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.imports.lookup.ResolvedImportModuleView
import io.xmake.lang.xmake.analysis.resolution.ApiResolutionResult
import io.xmake.lang.xmake.analysis.resolution.QualifiedApiSelector
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.script.modules.ModulePath

internal class ImportedModuleMemberLookup(
    private val lookup: ProjectApiSemantics
) {

    @RequiresReadLock
    fun findDeclarationElement(
        module: ResolvedImportModuleView,
        receiverPath: String,
        memberName: String
    ): PsiElement? {
        val visibleModulePath = module.visibleModulePath(receiverPath) ?: return null
        return module.localDeclaration(visibleModulePath, memberName)?.resolveDeclarationElement()
    }

    fun resolve(
        module: ResolvedImportModuleView,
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

private fun ResolvedImportModuleView.visibleModulePath(receiverPath: String): String? {
    if (!isModuleLike) {
        return null
    }
    val suffix = receiverPath.substringAfter('.', "")
    return if (suffix.isEmpty()) {
        identifier
    } else {
        "$identifier.$suffix"
    }
}

private fun ResolvedImportModuleView.localDeclaration(visibleModulePath: String, memberName: String) =
    takeIf { it.identifier == visibleModulePath }
        ?.declarations
        ?.firstOrNull { declaration -> declaration.name == memberName }
