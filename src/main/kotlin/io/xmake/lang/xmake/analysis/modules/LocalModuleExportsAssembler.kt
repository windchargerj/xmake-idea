package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiManager
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

internal class LocalModuleExportsAssembler(private val project: Project) {

    /** xmake loads a module without a sandbox from its core directory alone: there the script's
     *  `return` value is the module, a local table the script fills
     *  (`core/sandbox/modules/import/core/sandbox/module.lua`, `_find_and_load`). Everywhere else
     *  the script runs in a sandbox, which drops that value and keeps the public functions new to
     *  the script (`core/sandbox/sandbox.lua`, `sandbox:module`). */
    fun extract(module: ResolvedModuleFile, modulePath: String): ResolvedImportedModuleExports {
        val returnedTable = module.searchRootSource == ModuleSearchRootSource.XMAKE_CORE_IMPORT_MODULES
        return extractLocalExports(
            moduleFile = module.file,
            modulePath = modulePath,
            psiExportsExtractor = if (returnedTable) {
                LocalModuleExportExtractor::extractReturnedTableFacts
            } else {
                LocalModuleExportExtractor::extractTopLevelPublicFunctionFacts
            },
            textExportsExtractor = if (returnedTable) {
                { moduleFile -> LocalModuleExportExtractor.extractReturnedTableFacts(project, moduleFile) }
            } else {
                { moduleFile -> LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(project, moduleFile) }
            }
        )
    }

    private fun extractLocalExports(
        moduleFile: VirtualFile,
        modulePath: String,
        psiExportsExtractor: (XMakeFile) -> List<PsiModuleExport>,
        textExportsExtractor: (VirtualFile) -> List<PsiModuleExport>
    ): ResolvedImportedModuleExports = ReadAction.computeBlocking<ResolvedImportedModuleExports, RuntimeException> {
        val psiFile = PsiManager.getInstance(project).findFile(moduleFile) as? XMakeFile
        val declarations = psiFile?.let(psiExportsExtractor) ?: textExportsExtractor(moduleFile)
        val boundDeclarations = declarations.map { it.attachSourceFile(project, moduleFile) }

        ResolvedImportedModuleExports(
            identifier = modulePath,
            apis = boundDeclarations.map { declaration -> createLocalApiModel(modulePath, declaration) },
            declarations = boundDeclarations,
            kind = ImportedObjectKind.MODULE
        )
    }

    private fun createLocalApiModel(modulePath: String, declaration: PsiModuleExport): ApiModel =
        ApiModel(
            fullName = "$modulePath.${declaration.name}",
            name = declaration.name,
            type = ApiType.ScriptApi.ExtensionModuleApi(ModulePath(modulePath)),
            availability = ApiAvailability.SCRIPT_ONLY
        )
}
