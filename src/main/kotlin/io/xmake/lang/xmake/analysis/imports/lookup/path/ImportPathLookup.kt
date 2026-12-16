package io.xmake.lang.xmake.analysis.imports.lookup.path

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.description.project.DescriptionModel
import io.xmake.lang.xmake.analysis.imports.syntax.PsiScriptImportCallParser
import io.xmake.lang.xmake.analysis.modules.ImportModuleFileResolver
import io.xmake.lang.xmake.analysis.modules.LocalModuleSearch

class ImportPathLookup internal constructor(
    private val extensionChildModulesProvider: (String) -> Collection<String>
) {

    private fun importCallAt(position: PsiElement?): LuaFunctionCall? =
        position
            ?.let { PsiTreeUtil.getParentOfType(it, LuaFunctionCall::class.java) }
            ?.takeIf { PsiScriptImportCallParser.isImportCall(it) }

    fun childModules(
        parentPath: String,
        position: PsiElement? = null
    ): List<String> {
        val normalizedParentPath = parentPath.trim().trimEnd('.')
        val importCall = importCallAt(position)
        return ImportModuleFileResolver.childModules(
            parentPath = normalizedParentPath,
            currentFileStem = ImportModuleFileResolver.currentFileStemOf(position),
            search = LocalModuleSearch(
                scriptDirectory = ImportModuleFileResolver.scriptDirectoryOf(position),
                rootDir = importCall?.let(PsiScriptImportCallParser::resolveRootDir),
                noLocal = importCall?.let(PsiScriptImportCallParser::resolveNoLocal) ?: false,
                moduleDirectories = position?.let { DescriptionModel.forPlace(it) }?.moduleDirectories.orEmpty(),
            ),
            extensionChildModules = extensionChildModulesProvider(normalizedParentPath)
        )
    }
}
