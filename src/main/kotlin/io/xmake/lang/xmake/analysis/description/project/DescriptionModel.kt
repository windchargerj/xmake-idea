package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.calls.CallBindings
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.description.ownership.DescriptionProjects
import io.xmake.lang.xmake.analysis.location.storedFileOrNull
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.shared.XMAKE_LUA_FILE_NAME

/** [files] keeps first-load order. [loads] and [globalWrites] retain every execution. */
internal class DescriptionModel(
    val files: List<DescriptionSource>,
    val loads: List<FileLoad>,
    private val globalWrites: List<LuaIdentifier>,
    private val writeCountAtRead: Map<LuaIdentifier, Int>,
    moduleDirectoryAdditions: List<ModuleDirectoryAddition>,
    private val includeOrigins: Map<LuaFunctionCall, Set<VirtualFile>>,
) {
    private val loadsBySource = loads.filterNot { it.skippedByCycle }.groupBy { it.virtualFile }
    private val editorBindingsByFile = loadsBySource.values.associate { fileLoads ->
        fileLoads.first().source.psi to DescriptionBindings.merge(fileLoads.map { it.editorBindings })
    }

    private val declarationsWithAmbiguousCalls by lazy {
        buildSet {
            for (bindings in editorBindingsByFile.values) {
                for (targets in bindings.calls.values) {
                    if (targets.isAmbiguous) addAll(targets.luaDeclarations)
                }
            }
        }
    }

    fun bindingsFor(file: PsiFile): DescriptionBindings = editorBindingsByFile[file] ?: DescriptionBindings.EMPTY

    fun originsOf(call: LuaFunctionCall): Set<VirtualFile> = includeOrigins[call].orEmpty()

    fun hasLoaded(source: VirtualFile?): Boolean = source in loadsBySource

    val declarations: ProjectDeclarationIndex by lazy(LazyThreadSafetyMode.PUBLICATION) {
        DeclarationIndexer.build(loads)
    }

    /** Xmake searches the most recently added module directories first. */
    val moduleDirectories: List<VirtualFile> by lazy {
        moduleDirectoryAdditions.flatMap { it.directories() }.asReversed().distinct()
    }

    /** Prefer the actual read over a checkpoint at the function's definition. */
    fun globalWritesAt(place: PsiElement, offset: Int): Sequence<LuaIdentifier> {
        if (place is LuaIdentifier && offset == place.textOffset) {
            writeCountAtRead[place]?.let { return writesThrough(it) }
        }
        return globalWritesBefore(place.storedFileOrNull()?.virtualFile, offset)
    }

    /** All loads share one environment. The most recent completed write comes first. */
    fun globalWritesBefore(placeSource: VirtualFile?, offset: Int): Sequence<LuaIdentifier> {
        // Only loads that entered the file can reach an editor position. Use the earliest
        // such occurrence even when it made no calls or writes of its own.
        val reached = loadsBySource[placeSource]?.minOfOrNull { it.writeCountAt(offset) }
            ?: globalWrites.size

        return writesThrough(reached)
    }

    private fun writesThrough(count: Int): Sequence<LuaIdentifier> =
        globalWrites.subList(0, count).asReversed().asSequence()

    companion object {
        private val KEY = Key.create<CachedValue<DescriptionModel>>("xmake.description.project")

        /** Only observed executions can disagree. Unvisited and recovery sites have no such evidence. */
        fun isAmbiguousCall(call: LuaFunctionCall): Boolean {
            val model = forPlace(call) ?: return false
            return model.bindingsFor(call.containingFile).calls[call]?.isAmbiguous == true
        }

        fun hasAmbiguousCallsFor(declaration: LuaIdentifier): Boolean =
            forPlace(declaration)?.declarationsWithAmbiguousCalls?.contains(declaration) == true

        /** Used by declaration and path navigation. A single observed builtin call is sufficient. */
        fun isAlwaysShadowed(call: LuaFunctionCall): Boolean {
            val bindings = forPlace(call)?.bindingsFor(call.containingFile) ?: DescriptionBindings.EMPTY
            bindings.calls[call]?.let { return !it.mayCallBuiltin }
            // Include paths can still be opened in dead code. Declarations there are not targets.
            if (call.calleeName !in IncludeCall.names && DescriptionGlobals.isDefinitelyNotExecuted(call)) return true
            return bindings.builtinCandidate(call) == null
        }

        fun forPlace(place: PsiElement): DescriptionModel? {
            val file = place.storedFileOrNull() ?: return null
            if (file.project.isDisposed) return null
            val root = DescriptionProjects.rootDirectory(file)?.findChild(XMAKE_LUA_FILE_NAME) ?: file.virtualFile
            val owner = if (root == file.virtualFile) file else PsiManager.getInstance(file.project).findFile(root)
            // A plain Lua root without editor PSI can still be read from its virtual file.
            if (owner == null || !owner.isValid) return DescriptionTracer(file).build(root)

            return CachedValuesManager.getCachedValue(owner, KEY) {
                CachedValueProvider.Result.create(
                    DescriptionTracer(owner).build(root),
                    PsiModificationTracker.MODIFICATION_COUNT,
                    VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                    owner.project.xmakeAnalysis.catalog.apiModificationTracker,
                )
            }
        }
    }
}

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
