package io.xmake.lang.xmake.analysis.inference.imports

import com.intellij.openapi.project.Project
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.description.project.DescriptionModel
import io.xmake.lang.xmake.analysis.imports.syntax.PsiScriptImportCallParser
import io.xmake.lang.xmake.analysis.modules.ModuleExportResolver
import io.xmake.lang.xmake.analysis.modules.ImportModuleFileResolver
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.analysis.types.toXMakeType
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ModulePath

internal class ImportCallReturnTypeResolver(
    private val project: Project,
    private val lookup: ProjectApiCatalog
) {
    fun resolve(functionCall: LuaFunctionCall): XMakeType? {
        if (!PsiScriptImportCallParser.isImportCall(functionCall)) return null
        val spec = PsiScriptImportCallParser.parse(functionCall).getOrNull() ?: return null
        if (spec.tryImport) return null

        val resolver = ModuleExportResolver(
            project = project,
            lookup = lookup,
            scriptDirectory = ImportModuleFileResolver.scriptDirectoryOf(functionCall),
            moduleDirectories = DescriptionModel.forPlace(functionCall)?.moduleDirectories.orEmpty(),
        )
        val binding = ImportBinding(modulePath = spec.modulePath, rootDir = spec.rootDir, noLocal = spec.noLocal)
        val exports = resolver.resolve(binding) ?: return null
        return exports.kind.toXMakeType(ModulePath(exports.modulePathText))
    }
}
