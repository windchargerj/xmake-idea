package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.util.concurrency.ThreadingAssertions
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.language.source.FileIdentity
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared by the load walk and include references. Xmake processes each argument independently,
 * so an unknown argument or a missing path does not discard the other matches.
 * A null result means the call or its argument list could not be observed.
 */
internal object IncludePathResolver {

    /** One positional path, or one argument whose paths are unknown. */
    internal data class PathResolution(
        val argumentIndex: Int,
        /** The path written for a matchable argument; null when the argument itself is dynamic. */
        val pathText: String?,
        val outcome: Outcome,
    ) {
        /** The files this argument certainly loads. Dynamic, invalid and empty matches have none. */
        val files: List<VirtualFile>
            get() = (outcome as? Outcome.Matched)?.files.orEmpty()
    }

    internal sealed interface Outcome {
        data class Matched(val files: List<VirtualFile>) : Outcome

        data class NoMatch(val reason: IncludeFilePattern.NoMatchReason) : Outcome

        data class Unknown(val reason: UnknownReason) : Outcome
    }

    internal enum class UnknownReason {
        DYNAMIC_ARGUMENT,
        INVALID_PATH,
        UNPLACEABLE_PATH,
        BUILTIN_INCLUDES_UNAVAILABLE,
        READ_LIMIT_EXCEEDED,
    }

    private data class CacheKey(
        val callerPath: String,
        val callStartOffset: Int,
        val callEndOffset: Int,
    )

    private val CACHE_KEY = Key.create<CachedValue<ConcurrentHashMap<CacheKey, List<PathResolution>>>>(
        "xmake.description.includes.loads",
    )

    /** Resolves each argument or positional path of [call] relative to [caller], in
     *  argument order. Null when the call is not a plain unshadowed includes call, or the IDE
     *  cannot observe its argument list. */
    @RequiresReadLock
    fun resolve(call: LuaFunctionCall, caller: VirtualFile): List<PathResolution>? {
        ThreadingAssertions.assertReadAccess()
        ProgressManager.checkCanceled()
        if (!call.isValid || !DescriptionModel.mayCallXMakeBuiltin(call)) return null
        if (caller != call.containingFile?.virtualFile) return resolveBuiltin(call, caller)

        // A helper's source directory only applies when the call has no observed execution.
        val origins = DescriptionModel.forPlace(call)?.originsOf(call).orEmpty()
        if (origins.size <= 1) return resolveBuiltin(call, origins.singleOrNull() ?: caller)
        val visits = origins.map { resolveBuiltin(call, it) ?: return null }
        return visits.first().mapIndexed { index, path ->
            val outcomes = visits.map { it[index].outcome }.distinct()
            val outcome = outcomes.singleOrNull() ?: run {
                val files = outcomes.filterIsInstance<Outcome.Matched>().flatMap { it.files }.distinct()
                if (files.isEmpty()) return null
                Outcome.Matched(files)
            }
            path.copy(outcome = outcome)
        }
    }

    /** Cache only the path expansion. A repeated load can bind the same call differently. */
    @RequiresReadLock
    fun resolveBuiltin(call: LuaFunctionCall, caller: VirtualFile): List<PathResolution>? {
        val project = call.project
        if (project.isDisposed) return null
        val file = call.containingFile ?: return null
        if (!file.isValid || file.project !== project || file.originalFile !== file) return null
        val directory = caller.parent?.takeIf { it.isValid && it.isDirectory } ?: return null
        val callerPath = caller.path.ifBlank { caller.url }

        val cache = CachedValuesManager.getCachedValue(file, CACHE_KEY) {
            // The runtime catalog names the builtin includes directory an `@builtin/` load
            // resolves under, so catalog changes invalidate the cached path resolutions.
            CachedValueProvider.Result.create(
                ConcurrentHashMap<CacheKey, List<PathResolution>>(),
                PsiModificationTracker.MODIFICATION_COUNT,
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                project.xmakeAnalysis.catalog.apiModificationTracker,
            )
        }
        val key = CacheKey(callerPath, call.textRange.startOffset, call.textRange.endOffset)
        cache[key]?.let { return it }

        val resolutions = resolveArguments(call, project, directory, callerPath) ?: return null
        cache[key] = resolutions
        return resolutions
    }

    private fun resolveArguments(
        call: LuaFunctionCall,
        project: Project,
        directory: VirtualFile,
        callerPath: String,
    ): List<PathResolution>? {
        val arguments = IncludeCallParser.parseBuiltin(call, FileIdentity(callerPath))
            ?.arguments as? IncludeArguments.Complete
            ?: return null
        val pluginDirectories = call.calledFunction?.name == "add_plugindirs"
        val resolutions = mutableListOf<PathResolution>()
        for ((ordinal, argument) in arguments.values.withIndex()) {
            val subpaths = when (argument) {
                is IncludeArgument.ExactString -> listOf(argument.value)
                is IncludeArgument.TableLiteral -> argument.positionalPaths
                is IncludeArgument.Dynamic -> null
            }
            if (subpaths == null) {
                resolutions += PathResolution(ordinal, null, Outcome.Unknown(UnknownReason.DYNAMIC_ARGUMENT))
                continue
            }
            for (subpath in subpaths) {
                // add_plugindirs loads each immediate child directory.
                val requested = if (pluginDirectories) "$subpath/*" else subpath
                resolutions += PathResolution(
                    argumentIndex = ordinal,
                    pathText = subpath,
                    outcome = resolvePath(project, directory, requested, callerPath),
                )
            }
        }
        return resolutions
    }

    private fun resolvePath(
        project: Project,
        directory: VirtualFile,
        requested: String,
        callerPath: String,
    ): Outcome = when (val result = IncludeFilePattern.filesIn(project, directory, requested)) {
        is IncludeFilePattern.Result.Matched -> {
            val files = result.files.filter { it.path.ifBlank { it.url } != callerPath }
            if (files.isEmpty()) {
                Outcome.NoMatch(IncludeFilePattern.NoMatchReason.CALLER_FILE)
            } else {
                Outcome.Matched(files)
            }
        }

        is IncludeFilePattern.Result.NoMatch -> Outcome.NoMatch(result.reason)

        is IncludeFilePattern.Result.Unknown -> Outcome.Unknown(result.reason.toResolutionReason())
    }

    private fun IncludeFilePattern.UnknownReason.toResolutionReason(): UnknownReason = when (this) {
        IncludeFilePattern.UnknownReason.INVALID_PATH -> UnknownReason.INVALID_PATH
        IncludeFilePattern.UnknownReason.UNPLACEABLE_PATH -> UnknownReason.UNPLACEABLE_PATH
        IncludeFilePattern.UnknownReason.BUILTIN_INCLUDES_UNAVAILABLE -> UnknownReason.BUILTIN_INCLUDES_UNAVAILABLE
        IncludeFilePattern.UnknownReason.READ_LIMIT_EXCEEDED -> UnknownReason.READ_LIMIT_EXCEEDED
    }
}
