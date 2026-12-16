package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.location.storedFileOrNull
import io.xmake.lang.xmake.script.modules.ModulePathUtils

object ImportModuleFileResolver {
    fun scriptDirectoryOf(anchor: PsiElement?): VirtualFile? =
        anchor?.storedFileOrNull()?.virtualFile?.parent

    fun currentFileStemOf(anchor: PsiElement?): String? =
        anchor?.storedFileOrNull()?.virtualFile?.nameWithoutExtension

    internal fun resolveModuleFile(
        modulePath: String,
        search: LocalModuleSearch,
        project: Project? = null,
    ): ResolvedModuleFile? {
        val moduleSubpath = ModulePathUtils.moduleSubpath(modulePath)
        return LocalModuleSearchStrategy(search).resolve(moduleSubpath)
            ?: XMakeModuleSearchStrategy(project).resolve(moduleSubpath)
    }

    internal fun childModules(
        parentPath: String,
        currentFileStem: String?,
        search: LocalModuleSearch,
        extensionChildModules: Collection<String> = emptyList()
    ): List<String> {
        val localChildren = LocalModuleSearchStrategy(search).childModules(parentPath, currentFileStem)
        return (localChildren + extensionChildModules)
            .distinct()
            .sorted()
    }
}
