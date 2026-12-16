package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import java.io.File

/** `nolocal` skips the script directory or its `rootdir` replacement. Project module directories still apply. */
internal class LocalModuleSearch(
    private val scriptDirectory: VirtualFile?,
    private val rootDir: String? = null,
    private val noLocal: Boolean = false,
    private val moduleDirectories: Collection<VirtualFile> = emptyList(),
) {

    fun resolve(moduleSubpath: String): ResolvedModuleFile? =
        ModuleFileFinder.resolve(roots(), moduleSubpath, ModuleFileSource.LOCAL)

    fun roots(): List<ModuleSearchRoot> {
        val roots = linkedMapOf<String, ModuleSearchRoot>()
        if (!noLocal) roots.addRoot(scriptRoot())
        for (directory in moduleDirectories) {
            if (!directory.isValid || !directory.isDirectory) continue
            roots.addRoot(ModuleSearchRoot(virtualFile = directory, source = ModuleSearchRootSource.MODULE_DIRECTORY))
        }
        return roots.values.toList()
    }

    private fun scriptRoot(): ModuleSearchRoot? {
        if (rootDir.isNullOrBlank()) {
            return scriptDirectory?.let { ModuleSearchRoot(virtualFile = it, source = ModuleSearchRootSource.SCRIPT_DIRECTORY) }
        }
        if (File(rootDir).isAbsolute) {
            val normalized = ModuleSearchFilesystemPaths.normalizePath(rootDir)
            return ModuleSearchRoot(
                virtualFile = ModuleFileFinder.findFile(normalized),
                localPath = normalized,
                source = ModuleSearchRootSource.ROOTDIR_ABSOLUTE
            )
        }

        val directory = scriptDirectory ?: return null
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
