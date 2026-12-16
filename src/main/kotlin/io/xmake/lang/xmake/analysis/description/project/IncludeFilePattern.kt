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
 * The result keeps "none matched" separate from "the IDE cannot decide". A missing directory or
 * literal file is a definite [Result.NoMatch]. A malformed, unplaceable or too-large pattern is
 * [Result.Unknown].
 */
internal object IncludeFilePattern {

    /** The files one path names, when the path is decidable. */
    internal sealed interface Result {
        data class Matched(val files: List<VirtualFile>) : Result

        data class NoMatch(val reason: NoMatchReason) : Result

        data class Unknown(val reason: UnknownReason) : Result
    }

    internal enum class NoMatchReason {
        /** A directory on the path does not exist. */
        MISSING_DIRECTORY,

        /** The path exists far enough to match, but names no file the IDE would load. */
        NO_FILES,

        /** A match is the file that writes the include; the IDE excludes it to keep the walk finite. */
        CALLER_FILE,
    }

    internal enum class UnknownReason {
        /** The path is blank or uses a wildcard form the IDE has not established. */
        INVALID_PATH,

        /** The path points outside the caller directory and the builtin includes directory. */
        UNPLACEABLE_PATH,

        /** The builtin installation's includes directory cannot be found. */
        BUILTIN_INCLUDES_UNAVAILABLE,

        /** Reading all reachable directory entries would exceed the editor's walk budget. */
        READ_LIMIT_EXCEEDED,
    }

    private const val BUILTIN_PREFIX = "@builtin/"

    /** Bound directory reads during editor queries, including recursive wildcards. */
    private const val DEFAULT_MAX_READ_ENTRIES = 100_000

    private val REPEATED_SEPARATOR = Regex("/+")

    fun filesIn(project: Project, directory: VirtualFile, path: String): Result =
        filesIn(project, directory, path, DEFAULT_MAX_READ_ENTRIES)

    /** [maxReadEntries] is an injection point for the read-budget test; production callers keep
     *  the editor-sized default. */
    internal fun filesIn(
        project: Project,
        directory: VirtualFile,
        path: String,
        maxReadEntries: Int,
    ): Result {
        require(maxReadEntries >= 0) { "maxReadEntries must not be negative" }
        ProgressManager.checkCanceled()
        if (path.isBlank() || path.any { it in "?[]|" }) {
            return Result.Unknown(UnknownReason.INVALID_PATH)
        }
        if (path.startsWith(BUILTIN_PREFIX)) {
            val includes = xmakeIncludesDirectory(project)
                ?: return Result.Unknown(UnknownReason.BUILTIN_INCLUDES_UNAVAILABLE)
            return filesUnder(includes, path.removePrefix(BUILTIN_PREFIX), maxReadEntries)
        }
        if (path.startsWith('@') || ':' in path || path.startsWith('/') || path.startsWith('\\') || "{rootdir}" in path) {
            return Result.Unknown(UnknownReason.UNPLACEABLE_PATH)
        }
        return filesUnder(directory, path, maxReadEntries)
    }

    private fun xmakeIncludesDirectory(project: Project): VirtualFile? =
        XMakeModuleSearchEnvironment.builtinIncludesDirectory(project)
            ?.let(ModuleFileFinder::findFile)
            ?.takeIf { it.isValid && it.isDirectory }

    private fun filesUnder(base: VirtualFile, path: String, maxReadEntries: Int): Result {
        val target = path.replace('\\', '/').replace(REPEATED_SEPARATOR, "/").removePrefix("./")
        if (target.isBlank()) return Result.Unknown(UnknownReason.INVALID_PATH)
        val requested = if (target.endsWith(".lua")) target else "${target.trimEnd('/')}/${XMAKE_LUA_FILE_NAME}"
        val firstWildcard = requested.indexOf('*')
        if (firstWildcard < 0) {
            return literalFile(base, requested)
        }
        return matched(base, requested, firstWildcard, maxReadEntries)
    }

    /** A literal path either reaches a loadable file, misses after an existing parent, or misses
     *  because an intermediate directory is absent. */
    private fun literalFile(base: VirtualFile, requested: String): Result {
        val target = base.findFileByRelativePath(requested)
        if (target == null) {
            val parentPath = requested.substringBeforeLast('/', "")
            val parent = if (parentPath.isEmpty()) base else base.findFileByRelativePath(parentPath)
            if (parent?.isValid != true || !parent.isDirectory) {
                return Result.NoMatch(NoMatchReason.MISSING_DIRECTORY)
            }
            return Result.NoMatch(NoMatchReason.NO_FILES)
        }
        if (!target.isValid || target.isDirectory) return Result.NoMatch(NoMatchReason.NO_FILES)
        return Result.Matched(listOf(target))
    }

    /** xmake reads the directory the first wildcard is in, as deep as the wildcards can reach,
     *  and keeps the files whose whole path the pattern covers. */
    private fun matched(base: VirtualFile, pattern: String, firstWildcard: Int, maxReadEntries: Int): Result {
        val rootPath = pattern.substring(0, firstWildcard).substringBeforeLast('/', "")
        val root = if (rootPath.isEmpty()) base else base.findFileByRelativePath(rootPath)
        if (root?.isValid != true || !root.isDirectory) {
            return Result.NoMatch(NoMatchReason.MISSING_DIRECTORY)
        }
        val directoryDepth = if ("**" in pattern) Int.MAX_VALUE else pattern.substring(firstWildcard).count { it == '/' }
        val covers = Regex(
            pattern.translated(),
            if (base.fileSystem.isCaseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE),
        )
        val found = PatternSearch(covers, directoryDepth, root, rootPath, maxReadEntries).files()
            ?: return Result.Unknown(UnknownReason.READ_LIMIT_EXCEEDED)
        return if (found.isEmpty()) Result.NoMatch(NoMatchReason.NO_FILES) else Result.Matched(found)
    }

    /** The directory walk of one wildcard pattern: it reads the directories its wildcards can
     *  reach, keeps the files the pattern covers, and follows at most [maxReadEntries]
     *  entries. */
    private class PatternSearch(
        private val covers: Regex,
        private val directoryDepth: Int,
        private val root: VirtualFile,
        private val rootPath: String,
        private val maxReadEntries: Int,
    ) {
        private var entriesRead = 0
        private val found = mutableListOf<VirtualFile>()

        /** The files the pattern covers, sorted by path; null when the read limit is passed. */
        fun files(): List<VirtualFile>? =
            if (collect(root, rootPath, 0)) found.sortedBy { it.path } else null

        /** Returns false when the read limit is passed. */
        private fun collect(directory: VirtualFile, directoryPath: String, depth: Int): Boolean {
            ProgressManager.checkCanceled()
            val children = directory.children
            entriesRead += children.size
            if (entriesRead > maxReadEntries) return false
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
}
