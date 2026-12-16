package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.language.XMakeLanguage

internal object LocalModuleTextPsiParser {
    private val log = logger<LocalModuleTextPsiParser>()

    fun parse(text: String, project: Project): PsiFile? =
        try {
            PsiFileFactory.getInstance(project).createFileFromText("module.lua", XMakeLanguage, text)
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: RuntimeException) {
            log.warn("Could not parse Lua module", e)
            null
        }

    /** Keep offsets for navigation without retaining the temporary PSI file. */
    fun declarations(
        project: Project,
        text: String,
        catalog: ProjectApiCatalog = project.xmakeAnalysis.catalog,
    ): LuaExportDeclarations? {
        val file = parse(text, project) ?: return null
        val exports = LocalModulePsiExportScanner.scan(file, catalog.scriptTopLevelApiNames()) ?: return null
        return LuaExportDeclarations(
            exports.publicFunctionDeclarations.map { it.detached() },
            exports.tableMemberDeclarations.map { it.detached() },
        )
    }

    private fun PsiModuleExport.detached() = PsiModuleExport.detached(name, declarationOffset, declarationText)
}
