package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.vfs.VirtualFile
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier

/** After [endOffset] in this load, the first [eventIndex] global writes have run. */
internal data class GlobalWriteCheckpoint(
    val endOffset: Int,
    val eventIndex: Int,
)

/** One load, including a skipped cycle. Loading the same source again creates a new occurrence. */
internal class DescriptionLoadEvent(
    val file: DescriptionSource,
    /** A dynamic namespace on the include path makes the inherited namespace unknown. */
    val namespacePath: List<String>?,
    /** Declaration indexing visits a call before its arguments and callbacks within this load. */
    val callsInPreorder: List<LuaFunctionCall>,
    private val entryEvent: Int,
    private val timeline: List<GlobalWriteCheckpoint>,
) {
    val virtualFile: VirtualFile get() = file.virtualFile

    /** Checkpoints follow execution order. Several writes can share the same outer call site. */
    internal fun eventIndexAt(offset: Int): Int =
        timeline.lastOrNull { it.endOffset <= offset }?.eventIndex ?: entryEvent
}

/** Both the source and the identifier matter for includes parsed on demand. */
internal data class GlobalWriteEvent(
    val file: DescriptionSource,
    val identifier: LuaIdentifier,
)

/** [files] keeps first-load order. [loads] and [globalWrites] retain every execution. */
internal class DescriptionExecutionTrace(
    val files: List<DescriptionSource>,
    val loads: List<DescriptionLoadEvent>,
    private val globalWrites: List<GlobalWriteEvent>,
    moduleDirectoryAdditions: List<ModuleDirectoryAddition>,
) {
    val moduleDirectories: List<VirtualFile> by lazy {
        moduleDirectoryAdditions.flatMap { it.directories() }.asReversed().distinct()
    }

    /** All loads share one environment, including writes by the file containing the query. */
    fun globalWritesBefore(placeSource: VirtualFile?, offset: Int): Sequence<GlobalWriteEvent> {
        // A single editor position represents every load. Later loads must not leak writes
        // into earlier ones. Outside the trace the whole timeline is available.
        val reached = loads.asSequence()
            .filter { it.virtualFile == placeSource }
            .minOfOrNull { it.eventIndexAt(offset) }
            ?: globalWrites.size

        return globalWrites.subList(0, reached).asReversed().asSequence()
    }
}
