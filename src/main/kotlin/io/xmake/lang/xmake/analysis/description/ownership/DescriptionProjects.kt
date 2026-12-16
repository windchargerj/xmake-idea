package io.xmake.lang.xmake.analysis.description.ownership

import com.intellij.openapi.util.Key
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import io.xmake.lang.xmake.analysis.location.storedFileOrNull
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.language.xmakeCatalogSource
import io.xmake.shared.XMAKE_LUA_FILE_NAME

/** Scope construction and include tracing both need ownership, so it must depend only on paths and catalog data. */
internal object DescriptionProjects {
    private data class Owner(val root: VirtualFile?, val usesProjectCatalog: Boolean)

    private val OWNER = Key.create<CachedValue<Owner>>("xmake.description.owner")

    fun rootDirectory(place: PsiElement): VirtualFile? = owner(place)?.root

    fun usesProjectCatalog(place: PsiElement): Boolean = owner(place)?.usesProjectCatalog == true

    private fun owner(place: PsiElement): Owner? {
        val file = place.storedFileOrNull() ?: return null
        if (file.project.isDisposed) return null
        return CachedValuesManager.getCachedValue(file, OWNER) {
            CachedValueProvider.Result.create(
                findOwner(file),
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                file.project.xmakeAnalysis.catalog.apiModificationTracker,
            )
        }
    }

    /** Search for the outermost xmake.lua up to the configured root. Only reported includes can cross that boundary. */
    private fun findOwner(file: PsiFile): Owner {
        val source = file.project.xmakeCatalogSource
        val configured = source.localProjectDirectory?.takeIf { it.isNotBlank() }?.let(FileUtil::toCanonicalPath)
        val environment = (source.apiCatalog() as? CatalogSnapshot.Ready)?.value?.environment
        val loaded = environment?.descriptionFiles.orEmpty()
        val virtualFile = file.virtualFile
        val reported = loaded.any { FileUtil.pathsEqual(it, virtualFile.path) }
        var root: VirtualFile? = null
        for (directory in generateSequence(virtualFile.parent) { it.parent }) {
            if (directory.findChild(XMAKE_LUA_FILE_NAME)?.isDirectory != false) continue
            if (configured != null && FileUtil.pathsEqual(directory.path, configured)) {
                // A nested project absent from the runtime's load list keeps its own root.
                if (root != null && loaded.isNotEmpty() && !reported) return Owner(root, false)
                return Owner(directory, true)
            }
            root = directory
        }
        if (reported && configured != null) {
            val directory = virtualFile.fileSystem.findFileByPath(configured)
            if (directory?.findChild(XMAKE_LUA_FILE_NAME)?.isDirectory == false) {
                return Owner(directory, true)
            }
        }
        val unconfigured = configured == null && source.allowHostFallback && loaded.isEmpty()
        return Owner(root, reported || unconfigured)
    }
}
