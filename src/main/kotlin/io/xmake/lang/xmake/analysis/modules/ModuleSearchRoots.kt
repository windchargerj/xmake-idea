package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.vfs.VirtualFile
import java.io.File

internal data class ModuleSearchRoot(
    val virtualFile: VirtualFile? = null,
    val localPath: String? = null,
    val source: ModuleSearchRootSource
) {
    val identity: String
        get() = virtualFile?.url ?: localPath.orEmpty()
}

internal fun MutableMap<String, ModuleSearchRoot>.addRoot(root: ModuleSearchRoot?) {
    if (root == null) {
        return
    }
    if (root.identity.isBlank()) {
        return
    }
    putIfAbsent(root.identity, root)
}

internal fun MutableList<ModuleSearchRoot>.addLocalPathRoot(path: String, source: ModuleSearchRootSource) {
    val normalized = ModuleSearchFilesystemPaths.normalizePath(path)
    if (File(normalized).isDirectory) {
        add(ModuleSearchRoot(localPath = normalized, source = source))
    }
}
