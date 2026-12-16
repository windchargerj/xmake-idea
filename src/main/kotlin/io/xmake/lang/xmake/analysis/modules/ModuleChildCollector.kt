package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.progress.ProgressManager
import java.io.File

internal object ModuleChildCollector {

    /** A directory and a Lua file of the same name contribute the same path segment. */
    fun collect(
        roots: List<ModuleSearchRoot>,
        parentPath: String,
        currentFileStem: String?,
        extensionChildModules: Collection<String> = emptyList(),
    ): List<String> {
        val relativePath = parentPath.takeUnless { it.isBlank() }?.replace('.', '/')
        val excludedStem = if (relativePath == null) currentFileStem else null
        val names = extensionChildModules.toMutableSet()
        for (root in roots) {
            ProgressManager.checkCanceled()
            root.forEachChild(relativePath) { name, isDirectory ->
                if (isDirectory) {
                    names += name
                } else if (name.endsWith(".lua", ignoreCase = true)) {
                    val stem = name.substringBeforeLast('.')
                    if (stem != excludedStem) names += stem
                }
            }
        }
        return names.sorted()
    }

    private inline fun ModuleSearchRoot.forEachChild(
        relativePath: String?,
        visit: (name: String, isDirectory: Boolean) -> Unit,
    ) {
        val root = virtualFile
        if (root != null) {
            val parent = if (relativePath == null) root else root.findFileByRelativePath(relativePath)
            if (parent == null || !parent.isDirectory) return
            val children = parent.children
            ProgressManager.checkCanceled()
            for (child in children) {
                ProgressManager.checkCanceled()
                visit(child.name, child.isDirectory)
            }
            return
        }

        val path = localPath ?: return
        val parent = if (relativePath == null) File(path) else File(path, relativePath)
        if (!parent.isDirectory) return
        val children = parent.listFiles().orEmpty()
        ProgressManager.checkCanceled()
        for (child in children) {
            ProgressManager.checkCanceled()
            when {
                child.isDirectory -> visit(child.name, true)
                child.isFile -> visit(child.name, false)
            }
        }
    }
}
