package io.xmake.lang.xmake.analysis.imports.lookup.path

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.description.project.DescriptionModel
import io.xmake.lang.xmake.analysis.imports.syntax.PsiScriptImportCallParser
import io.xmake.lang.xmake.analysis.modules.ImportModuleFileResolver
import io.xmake.lang.xmake.analysis.modules.LocalModuleSearch

internal fun importChildren(
    parentPath: String,
    position: PsiElement,
    extensionChildren: (String) -> Collection<String>,
): List<String> {
    val normalizedParentPath = parentPath.trim().trimEnd('.')
    val importCall = PsiTreeUtil.getParentOfType(position, LuaFunctionCall::class.java)
        ?.takeIf { PsiScriptImportCallParser.isImportCall(it) }
    return ImportModuleFileResolver.childModules(
        parentPath = normalizedParentPath,
        currentFileStem = ImportModuleFileResolver.currentFileStemOf(position),
        search = LocalModuleSearch(
            scriptDirectory = ImportModuleFileResolver.scriptDirectoryOf(position),
            rootDir = importCall?.let(PsiScriptImportCallParser::resolveRootDir),
            noLocal = importCall?.let(PsiScriptImportCallParser::resolveNoLocal) ?: false,
            moduleDirectories = DescriptionModel.forPlace(position)?.moduleDirectories.orEmpty(),
        ),
        extensionChildModules = extensionChildren(normalizedParentPath)
    )
}
