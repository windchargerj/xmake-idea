package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.description.ownership.DescriptionProjects
import io.xmake.lang.xmake.analysis.location.storedFileOrNull
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.shared.XMAKE_LUA_FILE_NAME

/** [files] keeps first-load order. [loads] and [globalWrites] retain every execution. */
internal class DescriptionModel(
    val files: List<DescriptionSource>,
    val loads: List<DescriptionLoadEvent>,
    private val globalWrites: List<LuaIdentifier>,
    private val shadowedCalls: Set<LuaFunctionCall>,
    moduleDirectoryAdditions: List<ModuleDirectoryAddition>,
) {
    val declarations: ProjectDeclarationIndex by lazy(LazyThreadSafetyMode.PUBLICATION) {
        DeclarationIndexer.build(loads)
    }

    /** Xmake searches the most recently added module directories first. */
    val moduleDirectories: List<VirtualFile> by lazy {
        moduleDirectoryAdditions.flatMap { it.directories() }.asReversed().distinct()
    }

    /** All loads share one environment. The most recent completed write comes first. */
    fun globalWritesBefore(placeSource: VirtualFile?, offset: Int): Sequence<LuaIdentifier> {
        // Only loads that entered the file can reach an editor position. Use the earliest
        // such occurrence even when it made no calls or writes of its own.
        val reached = loads.asSequence()
            .filter { it.virtualFile == placeSource && !it.skippedByCycle }
            .minOfOrNull { it.writeCountAt(offset) }
            ?: globalWrites.size

        return globalWrites.subList(0, reached).asReversed().asSequence()
    }

    companion object {
        private val KEY = Key.create<CachedValue<DescriptionModel>>("xmake.description.project")

        /** A repeated call site remains a builtin candidate if any load used it as one. */
        fun isAlwaysShadowed(call: LuaFunctionCall): Boolean {
            val model = forPlace(call) ?: return false
            return call in model.shadowedCalls && model.loads.none { call in it.builtinCallsInPreorder }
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

/** At [visibleFrom] in this load, the first [writeCount] global writes have run. */
internal data class GlobalWriteCheckpoint(
    val visibleFrom: Int,
    val writeCount: Int,
    /** Inline callback writes stay inside their body until the call returns. */
    val visibleUntil: Int? = null,
) {
    fun appliesAt(offset: Int): Boolean = visibleFrom <= offset && (visibleUntil == null || offset < visibleUntil)
}

/** One load, including a skipped cycle. Loading the same source again creates a new occurrence. */
internal class DescriptionLoadEvent(
    val file: DescriptionSource,
    /** A dynamic namespace on the include path makes the inherited namespace unknown. */
    val namespacePath: List<String>?,
    /** A recursive include records the edge without entering the file again. */
    val skippedByCycle: Boolean,
    /** Declaration indexing visits a call before its arguments and callbacks within this load. */
    val builtinCallsInPreorder: List<LuaFunctionCall>,
    private val writesAtEntry: Int,
    private val timeline: List<GlobalWriteCheckpoint>,
) {
    val virtualFile: VirtualFile get() = file.virtualFile

    /** Checkpoints follow execution order. Several writes can share the same outer call site. */
    fun writeCountAt(offset: Int): Int =
        timeline.lastOrNull { it.appliesAt(offset) }?.writeCount ?: writesAtEntry
}
