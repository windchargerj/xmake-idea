package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.KeyWithDefaultValue
import com.intellij.openapi.util.ModificationTracker
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.util.containers.CollectionFactory
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.language.luaDialect

/** Cache both loading modes together. Only the module, its dialect and the API catalog affect them. */
internal object LocalModulePsiExportCache {
    private val psiExports = Key.create<CachedValue<LuaExportDeclarations?>>("xmake.module.psi.exports")
    // Virtual files are shared across projects. The provider captures both the project and the file.
    private val textExports = KeyWithDefaultValue.create("xmake.module.text.exports") {
        CollectionFactory.createConcurrentWeakKeySoftValueMap<VirtualFile, CachedValue<LuaExportDeclarations?>>()
    }

    fun get(file: PsiFile): LuaExportDeclarations? =
        CachedValuesManager.getCachedValue(file, psiExports) {
            val catalog = file.project.xmakeAnalysis.catalog
            val declarations = LocalModulePsiExportScanner.scan(file, catalog.scriptTopLevelApiNames())
            result(declarations, file.contentOf(), catalog, file.project)
        }

    fun get(project: Project, file: VirtualFile): LuaExportDeclarations? =
        textExports.getRequired(project).getOrPut(file) { textDeclarations(project, file) }.value

    private fun textDeclarations(project: Project, file: VirtualFile): CachedValue<LuaExportDeclarations?> =
        CachedValuesManager.getManager(project).createCachedValue({
            val text = FileDocumentManager.getInstance().getDocument(file)?.text
                ?: file.inputStream.bufferedReader().use { it.readText() }
            val catalog = project.xmakeAnalysis.catalog
            val exports = LocalModuleTextPsiParser.declarations(project, text, catalog)
            result(exports, file.contentOf(), catalog, project)
        }, false)

    private fun result(
        declarations: LuaExportDeclarations?,
        content: ModificationTracker,
        catalog: ProjectApiCatalog,
        project: Project,
    ) = CachedValueProvider.Result.create(declarations, content, catalog.apiModificationTracker, project.luaDialect)
}
