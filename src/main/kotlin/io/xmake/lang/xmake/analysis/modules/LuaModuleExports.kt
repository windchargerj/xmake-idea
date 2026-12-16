package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

/** Reads the members Xmake exposes for the Lua file's loading mode. */
internal class LuaModuleExports(private val project: Project) : LuaModuleReader {

    override fun extract(module: ResolvedModuleFile, modulePath: String): ModuleExports =
        ReadAction.computeBlocking<ModuleExports, RuntimeException> {
            val memberDeclarations = exportedMembers(module).map { it.attachSourceFile(project, module.file) }
            ModuleExports(
                modulePathText = modulePath,
                apis = memberDeclarations.map { createLocalApiModel(modulePath, it) },
                memberDeclarations = memberDeclarations,
                fileSource = module.source,
                kind = ImportedObjectKind.MODULE
            )
        }

    // Only core imports keep the returned table. Xmake's sandbox exports new public functions.
    private fun exportedMembers(module: ResolvedModuleFile): List<PsiModuleExport> =
        if (module.searchRootSource == ModuleSearchRootSource.XMAKE_CORE_IMPORT_MODULES) {
            LocalModuleExportExtractor.extractReturnedTableFacts(project, module.file)
        } else {
            LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(project, module.file)
        }

    private fun createLocalApiModel(modulePath: String, declaration: PsiModuleExport): ApiModel =
        ApiModel(
            fullName = "$modulePath.${declaration.name}",
            name = declaration.name,
            type = ApiType.ScriptApi.ExtensionModuleApi(ModulePath(modulePath)),
            availability = ApiAvailability.SCRIPT_ONLY
        )
}
