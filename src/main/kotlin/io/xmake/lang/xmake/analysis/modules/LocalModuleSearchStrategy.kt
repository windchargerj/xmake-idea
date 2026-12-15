package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import java.io.File

/** Where `import` looks in the project itself, before the xmake installation: the directory
 *  of the script or the one `rootdir` names, and each directory the project adds. `nolocal`
 *  leaves out the first and none of the others. */
internal data class LocalModuleSearch(
    val scriptDirectory: VirtualFile?,
    val rootDir: String? = null,
    val noLocal: Boolean = false,
    val moduleDirectories: Collection<VirtualFile> = emptyList(),
)

/** How the local search answers: it tries every root of the search in the order xmake looks
 *  (`core/sandbox/modules/import/core/sandbox/module.lua`, `import`). */
internal class LocalModuleSearchStrategy(
    private val search: LocalModuleSearch,
) {

    fun resolve(moduleSubpath: String): ResolvedModuleFile? {
        searchRoots().forEach { root ->
            val candidate = ModuleFileFinder.findModule(root, moduleSubpath)
            if (candidate != null) {
                return ResolvedModuleFile(candidate.file, candidate.kind, ModuleFileSource.LOCAL, root.source)
            }
        }
        return null
    }

    fun childModules(parentPath: String, currentFileStem: String?): List<String> =
        searchRoots().flatMap { root ->
            ModuleChildCollector.collect(root, parentPath, currentFileStem)
        }.distinct().sorted()

    private fun searchRoots(): List<ModuleSearchRoot> {
        val roots = linkedMapOf<String, ModuleSearchRoot>()
        if (!search.noLocal) {
            if (search.rootDir.isNullOrBlank()) {
                roots.addRoot(search.scriptDirectory?.let {
                    ModuleSearchRoot(virtualFile = it, source = ModuleSearchRootSource.SCRIPT_DIRECTORY)
                })
            } else {
                roots.addRoot(resolveRootDir(search.scriptDirectory, search.rootDir))
            }
        }
        search.moduleDirectories.forEach { directory ->
            roots.addRoot(
                directory
                    .takeIf { it.isValid && it.isDirectory }
                    ?.let { ModuleSearchRoot(virtualFile = it, source = ModuleSearchRootSource.MODULE_DIRECTORY) }
            )
        }
        return roots.values.toList()
    }

    private fun resolveRootDir(
        scriptDirectory: VirtualFile?,
        rootDir: String?
    ): ModuleSearchRoot? {
        if (rootDir.isNullOrBlank()) {
            return null
        }
        if (File(rootDir).isAbsolute) {
            val normalized = ModuleSearchFilesystemPaths.normalizePath(rootDir)
            return ModuleSearchRoot(
                virtualFile = ModuleFileFinder.findFile(normalized),
                localPath = normalized,
                source = ModuleSearchRootSource.ROOTDIR_ABSOLUTE
            )
        }

        scriptDirectory?.let { directory ->
            VfsUtilCore.findRelativeFile(rootDir, directory)?.let { resolved ->
                return ModuleSearchRoot(
                    virtualFile = resolved,
                    source = ModuleSearchRootSource.ROOTDIR_RELATIVE_VIRTUAL
                )
            }
            if (directory.fileSystem is LocalFileSystem) {
                return ModuleSearchRoot(
                    localPath = ModuleSearchFilesystemPaths.pathOf(directory.path, rootDir),
                    source = ModuleSearchRootSource.ROOTDIR_RELATIVE_LOCAL_PATH
                )
            }
        }
        return null
    }
}
