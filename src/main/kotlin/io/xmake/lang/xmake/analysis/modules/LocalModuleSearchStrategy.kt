package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import java.io.File

/** `nolocal` skips the script directory or its `rootdir` replacement. Project module directories still apply. */
internal data class LocalModuleSearch(
    val scriptDirectory: VirtualFile?,
    val rootDir: String? = null,
    val noLocal: Boolean = false,
    val moduleDirectories: Collection<VirtualFile> = emptyList(),
)

internal class LocalModuleSearchStrategy(
    private val search: LocalModuleSearch,
) {

    fun resolve(moduleSubpath: String): ResolvedModuleFile? =
        ModuleFileFinder.resolve(searchRoots(), moduleSubpath, ModuleFileSource.LOCAL)

    fun childModules(parentPath: String, currentFileStem: String?): List<String> =
        searchRoots().flatMap { root ->
            ModuleChildCollector.collect(root, parentPath, currentFileStem)
        }.distinct().sorted()

    private fun searchRoots(): List<ModuleSearchRoot> {
        val roots = linkedMapOf<String, ModuleSearchRoot>()
        if (!search.noLocal) roots.addRoot(scriptRoot())
        for (directory in search.moduleDirectories) {
            if (!directory.isValid || !directory.isDirectory) continue
            roots.addRoot(ModuleSearchRoot(virtualFile = directory, source = ModuleSearchRootSource.MODULE_DIRECTORY))
        }
        return roots.values.toList()
    }

    private fun scriptRoot(): ModuleSearchRoot? {
        val directory = search.scriptDirectory
        val rootDir = search.rootDir
        if (rootDir.isNullOrBlank()) {
            return directory?.let { ModuleSearchRoot(virtualFile = it, source = ModuleSearchRootSource.SCRIPT_DIRECTORY) }
        }
        if (File(rootDir).isAbsolute) {
            val normalized = ModuleSearchFilesystemPaths.normalizePath(rootDir)
            return ModuleSearchRoot(
                virtualFile = ModuleFileFinder.findFile(normalized),
                localPath = normalized,
                source = ModuleSearchRootSource.ROOTDIR_ABSOLUTE
            )
        }

        if (directory == null) return null
        val resolved = VfsUtilCore.findRelativeFile(rootDir, directory)
        if (resolved != null) {
            return ModuleSearchRoot(virtualFile = resolved, source = ModuleSearchRootSource.ROOTDIR_RELATIVE_VIRTUAL)
        }
        if (directory.fileSystem !is LocalFileSystem) return null
        return ModuleSearchRoot(
            localPath = ModuleSearchFilesystemPaths.pathOf(directory.path, rootDir),
            source = ModuleSearchRootSource.ROOTDIR_RELATIVE_LOCAL_PATH
        )
    }
}
