package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.vfs.VirtualFile
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.calls.CallBindings
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings

/** Registered before executing the file. A recursive include leaves an empty load. */
internal class FileLoad(
    val source: DescriptionSource,
    val entry: InvocationEntry.File,
    val skippedByCycle: Boolean,
    private val writesAtEntry: Int,
) {
    val virtualFile: VirtualFile get() = source.virtualFile

    private val calls = mutableMapOf<LuaFunctionCall, CallBindings>()
    private val callers = mutableMapOf<LuaFunctionBody, MutableSet<LuaFunctionCall>>()
    private val builtins = mutableListOf<CallOccurrence>()
    val editorBindings = DescriptionBindings(calls, callers)
    val builtinCallsInPreorder: List<CallOccurrence> get() = builtins

    fun recordBuiltin(occurrence: CallOccurrence) {
        builtins += occurrence
    }

    fun recordCaller(body: LuaFunctionBody, site: LuaFunctionCall) {
        callers.getOrPut(body) { mutableSetOf() } += site
    }

    fun mergeBinding(site: LuaFunctionCall, binding: CallBindings) {
        calls.merge(site, binding, CallBindings::merge)
    }

    private class Checkpoint(val from: Int, val until: Int?, val writeCount: Int) {
        fun appliesAt(offset: Int) = from <= offset && (until == null || offset < until)
    }

    private val checkpoints = mutableListOf<Checkpoint>()

    /** Inside an inline callback the editor sees later arguments' effects, but not vice versa. */
    fun checkpoint(from: Int, until: Int?, writeCount: Int) {
        checkpoints += Checkpoint(from, until, writeCount)
    }

    fun writeCountAt(offset: Int): Int =
        checkpoints.lastOrNull { it.appliesAt(offset) }?.writeCount ?: writesAtEntry
}

internal sealed interface InvocationEntry {
    sealed interface File : InvocationEntry
    data object RootFile : File
    class IncludedFile(val include: CallOccurrence) : File
    class Function(val caller: CallOccurrence) : InvocationEntry
}

/** One execution of a file body or named function, including its inline callbacks. */
internal class BlockInvocation(
    val definingLoad: FileLoad,
    val block: LuaBlock,
    val entry: InvocationEntry,
) {
    // Only includes change the directory used by includes() and add_moduledirs().
    val workingFile: VirtualFile = when (entry) {
        is InvocationEntry.File -> definingLoad.virtualFile
        is InvocationEntry.Function -> entry.caller.invocation.workingFile
    }

    private val calls = mutableMapOf<LuaFunctionCall, CallBindings>()
    val bindings = DescriptionBindings(calls)

    fun bind(site: LuaFunctionCall, binding: CallBindings) {
        calls[site] = binding
        definingLoad.mergeBinding(site, binding)
    }
}

/** One evaluation of a PSI call site. */
internal class CallOccurrence(val invocation: BlockInvocation, val site: LuaFunctionCall) {
    val definingLoad: FileLoad get() = invocation.definingLoad
}
