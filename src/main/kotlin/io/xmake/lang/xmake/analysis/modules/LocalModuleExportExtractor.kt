package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import io.xmake.lang.xmake.language.XMakeFile

/** A sandbox publishes new public functions. A core import keeps the script's return value. */
internal object LocalModuleExportExtractor {
    fun extractTopLevelPublicFunctionFacts(file: PsiFile): List<PsiModuleExport> =
        LocalModulePsiExportCache.get(file)?.publicFunctionDeclarations.orEmpty()

    fun extractReturnedTableFacts(file: PsiFile): List<PsiModuleExport> =
        LocalModulePsiExportCache.get(file)?.tableMemberDeclarations.orEmpty()

    fun extractTopLevelPublicFunctionFacts(project: Project, file: VirtualFile): List<PsiModuleExport> =
        declarations(project, file)?.publicFunctionDeclarations.orEmpty()

    fun extractReturnedTableFacts(project: Project, file: VirtualFile): List<PsiModuleExport> =
        declarations(project, file)?.tableMemberDeclarations.orEmpty()

    private fun declarations(project: Project, file: VirtualFile): LuaExportDeclarations? {
        val psi = PsiManager.getInstance(project).findFile(file)
        return if (psi is XMakeFile) LocalModulePsiExportCache.get(psi)
        else LocalModulePsiExportCache.get(project, file)
    }

    fun extractTopLevelPublicFunctionFacts(project: Project, text: String): List<PsiModuleExport> =
        LocalModuleTextPsiParser.declarations(project, text)?.publicFunctionDeclarations.orEmpty()

    fun extractReturnedTableFacts(project: Project, text: String): List<PsiModuleExport> =
        LocalModuleTextPsiParser.declarations(project, text)?.tableMemberDeclarations.orEmpty()
}
