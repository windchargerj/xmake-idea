package io.xmake.lang.xmake.analysis.inference.imports

import com.intellij.openapi.project.Project
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.analysis.description.project.DescriptionFiles
import io.xmake.lang.xmake.analysis.modules.ImportModuleExportsResolver
import io.xmake.lang.xmake.analysis.modules.ImportModuleFileResolver
import io.xmake.lang.xmake.analysis.script.imports.PsiScriptImportCallParser
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.analysis.types.toXMakeType
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ModulePath

internal class ImportCallReturnTypeResolver(
    private val project: Project,
    private val lookup: ProjectApiSemantics
) {
    fun resolve(functionCall: LuaFunctionCall): XMakeType? {
        if (!PsiScriptImportCallParser.isImportCall(functionCall)) {
            return null
        }
        val importSpec = PsiScriptImportCallParser.parse(functionCall).getOrNull() ?: return null
        if (importSpec.tryImport) {
            return null
        }
        val exports = ImportModuleExportsResolver(
            project = project,
            lookup = lookup,
            scriptDirectory = ImportModuleFileResolver.scriptDirectoryOf(functionCall),
            moduleDirectories = DescriptionFiles.moduleDirectories(functionCall),
        ).resolve(
            ImportBinding(
                modulePath = importSpec.modulePath,
                rootDir = importSpec.rootDir,
                noLocal = importSpec.noLocal
            )
        ) ?: return null
        return exports.kind.toXMakeType(ModulePath(exports.identifier))
    }
}
