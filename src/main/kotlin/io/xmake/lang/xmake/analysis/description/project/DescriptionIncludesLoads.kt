package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.concurrency.ThreadingAssertions
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.language.source.FileIdentity

/**
 * The files one `includes` call loads, per argument, by the rules xmake loads them by
 * (`core/base/interpreter.lua`, `api_builtin_includes`).
 *
 * This is the single traversal for that question. `DescriptionFiles` drives its project walk
 * from it, and the include reference resolver answers a string argument from it; neither walks
 * the arguments itself.
 *
 * The semantics are xmake's, per argument: xmake evaluates every argument and loads what it gets,
 * warning on a path no file matches and going on (`api_builtin_includes`). An argument the IDE
 * cannot expand statically (`dynamic`, a table whose positional items are not exact strings)
 * therefore contributes nothing while the other arguments of the same call still load. The IDE
 * alone leaves out the file the call is written in: xmake loads it as any other match, so a
 * pattern that reaches its own file recurses until the stack overflows.
 *
 * The loads are computed on demand and cached by nobody: the walk and the include reference ask
 * for them.
 *
 * `add_plugindirs` names directories in place of paths: xmake loads the `xmake.lua` of each
 * directory under every one of them (`core/project/project.lua`, `_api_add_plugindirs`), which
 * the wildcard over one directory level names.
 */
internal object DescriptionIncludesLoads {

    /** The loads of one argument: which subpath it names and the files that match it. */
    internal data class Load(
        val argumentOrdinal: Int,
        val requestedSubpath: String,
        val files: List<VirtualFile>,
    )

    /** The loads of [call] written in [caller], one [Load] per argument that names files, in
     *  argument order. Null when the call is not a plain unshadowed includes call, or the IDE
     *  cannot observe its arguments. */
    @RequiresReadLock
    fun of(call: LuaFunctionCall, caller: VirtualFile): List<Load>? {
        ThreadingAssertions.assertReadAccess()
        ProgressManager.checkCanceled()
        if (!call.isValid) return null
        val project = call.project
        if (project.isDisposed) return null
        val file = call.containingFile ?: return null
        if (!file.isValid || file.project !== project || file.originalFile !== file) return null
        val directory = caller.parent?.takeIf { it.isValid && it.isDirectory } ?: return null
        val callerPath = caller.path.ifBlank { caller.url }

        val arguments = DescriptionIncludesCallObserver.observe(call, FileIdentity(callerPath))
            ?.arguments as? DescriptionIncludesArgumentListKnowledge.Complete
            ?: return null

        val pluginDirectories = call.calledFunction?.name == "add_plugindirs"
        val loads = mutableListOf<Load>()
        arguments.arguments.forEachIndexed { ordinal, argument ->
            val subpaths = when (argument) {
                is DescriptionIncludesArgumentKnowledge.ExactString -> listOf(argument.value)
                is DescriptionIncludesArgumentKnowledge.TableLiteral -> argument.strings ?: emptyList()
                is DescriptionIncludesArgumentKnowledge.Dynamic -> emptyList()
            }
            subpaths.forEach { subpath ->
                val files = IncludeFilePattern.filesIn(
                    project,
                    directory,
                    if (pluginDirectories) "$subpath/*" else subpath,
                ).orEmpty()
                    .filter { it.path.ifBlank { it.url } != callerPath }
                if (files.isNotEmpty()) {
                    loads += Load(ordinal, subpath, files)
                }
            }
        }
        return loads
    }
}
