package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.PsiModificationTracker
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.description.ownership.DescriptionProjects
import io.xmake.lang.xmake.analysis.location.storedFileOrNull
import io.xmake.lang.xmake.analysis.project.cachedWithCatalog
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

        /** One builtin execution is enough. Unobserved calls use the file's Lua bindings. */
        fun mayCallXMakeBuiltin(call: LuaFunctionCall): Boolean {
            val bindings = forPlace(call)?.bindingsFor(call.containingFile) ?: DescriptionBindings.EMPTY
            return bindings.builtinCandidate(call) != null
        }

        fun forPlace(place: PsiElement): DescriptionModel? = withModel(place) { it }

        /** Lazy declaration indexing also interprets scopes and must see the load walk's catalog. */
        fun <T> withModel(place: PsiElement, query: (DescriptionModel) -> T): T? {
            val file = place.storedFileOrNull() ?: return null
            if (file.project.isDisposed) return null
            return file.project.xmakeAnalysis.catalog.withSnapshot { query(forFile(file)) }
        }

        private fun forFile(file: PsiFile): DescriptionModel {
            val root = DescriptionProjects.rootDirectory(file)?.findChild(XMAKE_LUA_FILE_NAME) ?: file.virtualFile
            val owner = if (root == file.virtualFile) file else PsiManager.getInstance(file.project).findFile(root)
            // A plain Lua root without editor PSI can still be read from its virtual file.
            if (owner == null || !owner.isValid) return DescriptionTracer(file).build(root)

            return owner.cachedWithCatalog(
                KEY,
                PsiModificationTracker.MODIFICATION_COUNT,
                VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
            ) {
                DescriptionTracer(owner).build(root)
            }
        }
    }
}
