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
    val options = PsiTreeUtil.getParentOfType(position, LuaFunctionCall::class.java)
        ?.takeIf(PsiScriptImportCallParser::isImportCall)
        ?.let(PsiScriptImportCallParser::options)
    return ImportModuleFileResolver.childModules(
        parentPath = normalizedParentPath,
        currentFileStem = ImportModuleFileResolver.currentFileStemOf(position),
        search = LocalModuleSearch(
            scriptDirectory = ImportModuleFileResolver.scriptDirectoryOf(position),
            rootDir = options?.rootDir,
            noLocal = options?.noLocal ?: false,
            moduleDirectories = DescriptionModel.forPlace(position)?.moduleDirectories.orEmpty(),
        ),
        extensionChildModules = extensionChildren(normalizedParentPath)
    )
}
