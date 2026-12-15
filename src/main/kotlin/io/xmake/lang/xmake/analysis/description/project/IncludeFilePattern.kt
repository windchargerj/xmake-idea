package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import io.xmake.lang.xmake.analysis.modules.ModuleFileFinder
import io.xmake.lang.xmake.analysis.modules.XMakeModuleSearchEnvironment
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME

/**
 * The files one path of `includes(...)` names, by the rules xmake loads them by
 * (`core/base/interpreter.lua`, `api_builtin_includes`; `core/base/os.lua`, `os.match`;
 * `core/base/path.lua`, `path.pattern`).
 *
 * A path without a wildcard names one file: itself when it ends in `.lua`, else the `xmake.lua`
 * of that directory. `*` covers part of one name and never a separator; `**` covers any number
 * of names. `@builtin/` names the `includes` directory of the xmake installation, the one the
 * module search reads.
 *
 * The files come sorted by path. An empty list means nothing matches, of which xmake warns and
 * then loads the rest. Null marks a path the IDE does not follow: one it cannot place, outside
 * the project directory or the xmake installation, or one with `?`, `[`, `]` or `|`. To xmake
 * `?` is no wildcard, and `|` separates exclusions (`core/base/os.lua`, `os.match`) whose
 * matching the IDE has not established.
 */
internal object IncludeFilePattern {

    private const val BUILTIN_PREFIX = "@builtin/"

    /** A wildcard that reads more entries than this is not followed: xmake reads as many, and
     *  the IDE has an editor to serve. */
    private const val MAX_READ_ENTRIES = 100_000

    private val REPEATED_SEPARATOR = Regex("/+")

    fun filesIn(project: Project, directory: VirtualFile, path: String): List<VirtualFile>? {
        ProgressManager.checkCanceled()
        if (path.isBlank() || path.any { it in "?[]|" }) return null
        if (path.startsWith(BUILTIN_PREFIX)) {
            val includes = xmakeIncludesDirectory(project) ?: return null
            return filesUnder(includes, path.removePrefix(BUILTIN_PREFIX))
        }
        if (path.startsWith('@') || ':' in path || path.startsWith('/') || path.startsWith('\\') || "{rootdir}" in path) {
            return null
        }
        return filesUnder(directory, path)
    }

    private fun xmakeIncludesDirectory(project: Project): VirtualFile? =
        XMakeModuleSearchEnvironment.builtinIncludesDirectory(project)
            ?.let(ModuleFileFinder::findFile)
            ?.takeIf { it.isValid && it.isDirectory }

    private fun filesUnder(base: VirtualFile, path: String): List<VirtualFile>? {
        var target = path.replace('\\', '/').replace(REPEATED_SEPARATOR, "/")
        if (target.startsWith("./")) target = target.substring(2)
        if (target.isBlank()) return null
        val requested = if (target.endsWith(".lua")) target else "${target.trimEnd('/')}/${XMAKE_LUA_FILE_NAME}"
        val firstWildcard = requested.indexOf('*')
        if (firstWildcard < 0) {
            return listOfNotNull(base.findFileByRelativePath(requested)?.takeIf { it.isValid && !it.isDirectory })
        }
        return matched(base, requested, firstWildcard)
    }

    /** xmake reads the directory the first wildcard is in, as deep as the wildcards can reach,
     *  and keeps the files whose whole path the pattern covers. */
    private fun matched(base: VirtualFile, pattern: String, firstWildcard: Int): List<VirtualFile>? {
        val rootPath = pattern.substring(0, firstWildcard).substringBeforeLast('/', "")
        val root = if (rootPath.isEmpty()) base else base.findFileByRelativePath(rootPath) ?: return emptyList()
        if (!root.isValid || !root.isDirectory) return emptyList()
        val directoryDepth = if ("**" in pattern) Int.MAX_VALUE else pattern.substring(firstWildcard).count { it == '/' }
        val covers = Regex(
            pattern.translated(),
            if (base.fileSystem.isCaseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE),
        )
        return PatternSearch(covers, directoryDepth, root, rootPath).files()
    }

    /** The directory walk of one wildcard pattern: it reads the directories its wildcards can
     *  reach, keeps the files the pattern covers, and follows at most [MAX_READ_ENTRIES]
     *  entries. */
    private class PatternSearch(
        private val covers: Regex,
        private val directoryDepth: Int,
        private val root: VirtualFile,
        private val rootPath: String,
    ) {
        private val read = ReadCount()
        private val found = mutableListOf<VirtualFile>()

        /** The files the pattern covers, sorted by path; null when the read limit is passed. */
        fun files(): List<VirtualFile>? =
            if (collect(root, rootPath, 0)) found.sortedBy { it.path } else null

        /** Returns false when the read limit is passed. */
        private fun collect(directory: VirtualFile, directoryPath: String, depth: Int): Boolean {
            ProgressManager.checkCanceled()
            val children = directory.children
            read.count += children.size
            if (read.count > MAX_READ_ENTRIES) return false
            children.forEach { child ->
                val path = if (directoryPath.isEmpty()) child.name else "$directoryPath/${child.name}"
                if (child.isDirectory) {
                    if (depth < directoryDepth && !collect(child, path, depth + 1)) {
                        return false
                    }
                } else if (covers.matches(path)) {
                    found += child
                }
            }
            return true
        }
    }

    /** xmake's `path.pattern`: `**` is `.*`, `*` is one name, and every other character is
     *  itself. */
    private fun String.translated(): String {
        val pattern = this
        return buildString {
            var index = 0
            while (index < pattern.length) {
                val char = pattern[index]
                if (char == '*') {
                    val recursive = index + 1 < pattern.length && pattern[index + 1] == '*'
                    append(if (recursive) ".*" else "[^/]*")
                    index += if (recursive) 2 else 1
                } else {
                    append(if (char.isLetterOrDigit() || char == '_') char.toString() else "\\$char")
                    index++
                }
            }
        }
    }

    private class ReadCount {
        var count = 0
    }
}
