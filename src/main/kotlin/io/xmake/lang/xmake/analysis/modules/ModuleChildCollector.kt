package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.vfs.VirtualFile
import java.io.File

internal object ModuleChildCollector {

    fun collect(root: ModuleSearchRoot, parentPath: String, currentFileStem: String?): List<String> =
        root.virtualFile?.let { collect(it, parentPath, currentFileStem) }
            ?: root.localPath?.let { collectLocal(it, parentPath, currentFileStem) }
            ?: emptyList()

    private fun collect(
        root: VirtualFile,
        parentPath: String,
        currentFileStem: String?
    ): List<String> {
        val parentDir = if (parentPath.isBlank()) {
            root
        } else {
            root.findFileByRelativePath(parentPath.replace('.', '/'))
        }
        if (parentDir == null || !parentDir.isDirectory) {
            return emptyList()
        }

        ProgressManager.checkCanceled()
        val children = parentDir.children
        ProgressManager.checkCanceled()
        return collectChildModuleNames(
            children = children.asIterable(),
            parentPath = parentPath,
            currentFileStem = currentFileStem,
            directoryName = { child -> if (child.isDirectory) child.name else null },
            luaFileStem = { child ->
                child
                    .takeUnless { it.isDirectory }
                    ?.takeIf { it.extension.equals("lua", ignoreCase = true) }
                    ?.nameWithoutExtension
            }
        )
    }

    private fun collectLocal(
        root: String,
        parentPath: String,
        currentFileStem: String?
    ): List<String> {
        val parentDir = if (parentPath.isBlank()) {
            File(root)
        } else {
            File(root, parentPath.replace('.', File.separatorChar))
        }
        if (!parentDir.isDirectory) {
            return emptyList()
        }

        ProgressManager.checkCanceled()
        val children = parentDir.listFiles().orEmpty()
        ProgressManager.checkCanceled()
        return collectChildModuleNames(
            children = children.asIterable(),
            parentPath = parentPath,
            currentFileStem = currentFileStem,
            directoryName = { child -> if (child.isDirectory) child.name else null },
            luaFileStem = { child ->
                child
                    .takeIf { it.isFile }
                    ?.takeIf { it.extension.equals("lua", ignoreCase = true) }
                    ?.nameWithoutExtension
            }
        )
    }

    private inline fun <T> collectChildModuleNames(
        children: Iterable<T>,
        parentPath: String,
        currentFileStem: String?,
        directoryName: (T) -> String?,
        luaFileStem: (T) -> String?
    ): List<String> {
        val excludeCurrentFileStem = parentPath.isBlank()
        return children
            .mapNotNull { child ->
                ProgressManager.checkCanceled()
                directoryName(child) ?: luaFileStem(child)?.takeUnless {
                    excludeCurrentFileStem && it == currentFileStem
                }
            }
            .distinct()
            .sorted()
    }
}
