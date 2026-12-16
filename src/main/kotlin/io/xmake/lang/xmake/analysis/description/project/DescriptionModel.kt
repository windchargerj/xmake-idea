package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import io.xmake.lang.xmake.analysis.description.ownership.DescriptionProjects
import io.xmake.lang.xmake.analysis.location.storedFileOrNull
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.shared.XMAKE_LUA_FILE_NAME

/** The root and its includes share one trace. Only declaration queries need the index. */
internal class DescriptionModel private constructor(val trace: DescriptionExecutionTrace) {
    val declarations: ProjectDeclarationIndex by lazy(LazyThreadSafetyMode.PUBLICATION) {
        DeclarationIndexer.build(trace)
    }

    companion object {
        private val KEY = Key.create<CachedValue<DescriptionModel>>("xmake.description.project")

        fun forPlace(place: PsiElement): DescriptionModel? {
            val file = place.storedFileOrNull() ?: return null
            if (file.project.isDisposed) return null
            val root = DescriptionProjects.rootDirectory(file)?.findChild(XMAKE_LUA_FILE_NAME) ?: file.virtualFile
            val owner = if (root == file.virtualFile) file else PsiManager.getInstance(file.project).findFile(root)
            // A plain Lua root without editor PSI can still be read from its virtual file.
            if (owner == null || !owner.isValid) return DescriptionModel(traceDescription(file, root))

            return CachedValuesManager.getCachedValue(owner, KEY) {
                CachedValueProvider.Result.create(
                    DescriptionModel(traceDescription(owner, root)),
                    PsiModificationTracker.MODIFICATION_COUNT,
                    VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                    owner.project.xmakeApi.apiModificationTracker,
                )
            }
        }
    }
}
