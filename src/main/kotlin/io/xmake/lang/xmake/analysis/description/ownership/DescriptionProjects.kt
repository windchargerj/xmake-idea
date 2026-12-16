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
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.language.xmakeCatalogSource
import io.xmake.shared.XMAKE_LUA_FILE_NAME

/** Ownership is needed while building scopes and tracing includes. Only inspect paths and
 *  the runtime's file list here, never the trace or the scope snapshot. */
internal object DescriptionProjects {
    private data class DescriptionProject(val root: VirtualFile?, val usesProjectCatalog: Boolean)

    private val PROJECT = Key.create<CachedValue<DescriptionProject>>("xmake.description.owner")

    fun rootDirectory(place: PsiElement): VirtualFile? = owner(place)?.root

    fun usesProjectCatalog(place: PsiElement): Boolean = owner(place)?.usesProjectCatalog == true

    private fun owner(place: PsiElement): DescriptionProject? {
        val file = place.storedFileOrNull() ?: return null
        if (file.project.isDisposed) return null
        return CachedValuesManager.getCachedValue(file, PROJECT) {
            CachedValueProvider.Result.create(
                findProject(file),
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                file.project.xmakeApi.apiModificationTracker,
            )
        }
    }

    /** Xmake searches up to the outermost xmake.lua. An explicit project directory bounds
     *  that walk. Only a reported include can connect a file outside it to the same project. */
    private fun findProject(file: PsiFile): DescriptionProject {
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
                if (root != null && loaded.isNotEmpty() && !reported) return DescriptionProject(root, false)
                return DescriptionProject(directory, true)
            }
            root = directory
        }
        if (reported && configured != null) {
            val directory = virtualFile.fileSystem.findFileByPath(configured)
            if (directory?.findChild(XMAKE_LUA_FILE_NAME)?.isDirectory == false) {
                return DescriptionProject(directory, true)
            }
        }
        val unconfigured = configured == null && source.allowHostFallback && loaded.isEmpty()
        return DescriptionProject(root, reported || unconfigured)
    }
}
