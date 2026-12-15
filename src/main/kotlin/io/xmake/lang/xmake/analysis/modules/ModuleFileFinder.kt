package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME
import java.io.File
import java.io.IOException

internal data class ModuleFileCandidate(
    val file: VirtualFile,
    val kind: ModuleFileKind
)

internal object ModuleFileFinder {

    private val LOG = logger<ModuleFileFinder>()

    fun findModule(root: ModuleSearchRoot, moduleSubpath: String): ModuleFileCandidate? =
        root.virtualFile?.let { findVirtualModule(it, moduleSubpath) }
            ?: root.localPath?.let { findLocalModule(it, moduleSubpath) }

    fun findFile(path: String): VirtualFile? =
        try {
            LocalFileSystem.getInstance().findFileByPath(path)
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: RuntimeException) {
            LOG.warn("Finding '$path' in the local file system failed; the path answers as absent", e)
            null
        }

    private fun findVirtualModule(root: VirtualFile, moduleSubpath: String): ModuleFileCandidate? {
        findRelativeVirtualFile(root, "$moduleSubpath.lua")
            ?.takeIf { it.exists() && !it.isDirectory }
            ?.let { return ModuleFileCandidate(it, ModuleFileKind.LUA_FILE) }

        val moduleDirectory = findRelativeVirtualFile(root, moduleSubpath)
            ?.takeIf { it.exists() && it.isDirectory }
            ?: return null
        val projectFile = moduleDirectory.findChild(XMAKE_LUA_FILE_NAME)
            ?.takeIf { it.exists() && !it.isDirectory }
        if (projectFile != null) {
            return when (nativeModuleKind(projectFile)) {
                ModuleFileKind.NATIVE_BINARY -> ModuleFileCandidate(moduleDirectory, ModuleFileKind.NATIVE_BINARY)
                ModuleFileKind.NATIVE_SHARED -> ModuleFileCandidate(moduleDirectory, ModuleFileKind.NATIVE_SHARED)
                else -> null
            }
        }
        return ModuleFileCandidate(moduleDirectory, ModuleFileKind.LUA_DIRECTORY)
    }

    private fun findLocalModule(root: String, moduleSubpath: String): ModuleFileCandidate? {
        val moduleFullPath = ModuleSearchFilesystemPaths.pathOf(root, moduleSubpath)
        findFile("$moduleFullPath.lua")
            ?.takeIf { it.exists() && !it.isDirectory }
            ?.let { return ModuleFileCandidate(it, ModuleFileKind.LUA_FILE) }

        val moduleDirectoryFile = File(moduleFullPath)
        if (!moduleDirectoryFile.isDirectory) {
            return null
        }
        val moduleDirectory = findFile(ModuleSearchFilesystemPaths.normalizePath(moduleDirectoryFile.path)) ?: return null
        val projectFile = File(moduleDirectoryFile, XMAKE_LUA_FILE_NAME)
        if (projectFile.isFile) {
            return when (nativeModuleKind(projectFile)) {
                ModuleFileKind.NATIVE_BINARY -> ModuleFileCandidate(moduleDirectory, ModuleFileKind.NATIVE_BINARY)
                ModuleFileKind.NATIVE_SHARED -> ModuleFileCandidate(moduleDirectory, ModuleFileKind.NATIVE_SHARED)
                else -> null
            }
        }
        return ModuleFileCandidate(moduleDirectory, ModuleFileKind.LUA_DIRECTORY)
    }

    private fun findRelativeVirtualFile(root: VirtualFile, relativePath: String): VirtualFile? {
        var current: VirtualFile? = root
        relativePath.split('/', '\\').forEach { segment ->
            current = when (segment) {
                "", "." -> current
                ".." -> current?.parent
                else -> current?.findChild(segment)
            }
            if (current == null) {
                return null
            }
        }
        return current
    }

    private fun nativeModuleKind(projectFile: VirtualFile): ModuleFileKind? =
        try {
            projectFile.inputStream.use { input -> nativeModuleKind(input.reader().readText()) }
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: IOException) {
            LOG.warn("Reading ${projectFile.path} failed; the directory answers as no native module", e)
            null
        }

    private fun nativeModuleKind(projectFile: File): ModuleFileKind? =
        try {
            nativeModuleKind(projectFile.readText())
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: IOException) {
            LOG.warn("Reading ${projectFile.path} failed; the directory answers as no native module", e)
            null
        }

    private fun nativeModuleKind(content: String): ModuleFileKind? {
        val kind = Regex("""add_rules\s*\(\s*["']module\.(binary|shared)["']""")
            .find(content)
            ?.groupValues
            ?.getOrNull(1)
            ?: return null
        return when (kind) {
            "binary" -> ModuleFileKind.NATIVE_BINARY
            "shared" -> ModuleFileKind.NATIVE_SHARED
            else -> null
        }
    }
}
