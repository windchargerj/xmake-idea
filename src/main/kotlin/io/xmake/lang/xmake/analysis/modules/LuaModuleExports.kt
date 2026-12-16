package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

/** Reads the members Xmake exposes for the Lua file's loading mode. */
internal class LuaModuleExports(private val project: Project) : LuaModuleReader {

    override fun extract(module: ResolvedModuleFile, modulePath: String): ModuleExports =
        ReadAction.computeBlocking<ModuleExports, RuntimeException> {
            val memberDeclarations = exportedMembers(module).map { it.attachSourceFile(project, module.file) }
            val path = ModulePath(modulePath)
            ModuleExports(
                modulePathText = modulePath,
                apis = memberDeclarations.map { ApiModel.luaModuleExport(path, it.name) },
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
}
