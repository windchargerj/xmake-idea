package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiFile
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.catalog.api.DomainKind

/** After [endOffset] in this load, the first [eventIndex] global writes have run. */
internal data class GlobalWriteCheckpoint(
    val endOffset: Int,
    val eventIndex: Int,
)

/**
 * Each include gets its own [index], even on a cycle where the body is skipped.
 * The root starts with an empty [namespacePath]. An unknown namespace at any include
 * on the way here makes the inherited path unknown (null).
 */
@ConsistentCopyVisibility
internal data class DescriptionLoadEvent internal constructor(
    val index: Int,
    /** The loaded file, shared with [DescriptionFiles.of]'s deduplicated file view. */
    val file: DescriptionSource,
    /** The load event that includes this one; null for the root. */
    val parent: DescriptionLoadEvent?,
    /** The `includes` call that triggers this load; null for the root. */
    val includeSite: IncludeSite?,
    val namespacePath: List<String>?,
    private val entryEvent: Int = 0,
    private val timeline: List<GlobalWriteCheckpoint> = emptyList(),
) {
    val virtualFile: VirtualFile
        get() = file.virtualFile

    val psi: PsiFile
        get() = file.psi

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
internal data class DescriptionExecutionTrace(
    val files: List<DescriptionSource>,
    val loads: List<DescriptionLoadEvent>,
    private val globalWrites: List<GlobalWriteEvent>,
    val executedCalls: List<DescriptionCallEvent>,
) {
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

    companion object {
        val EMPTY = DescriptionExecutionTrace(emptyList(), emptyList(), emptyList(), emptyList())
    }
}

/** One `LuaFunctionCall` the walk knows a load executes, with the domain it runs in. A call in
 *  a dynamic branch or a loop body is deliberately absent: the declared-name view keeps only
 *  what is certainly executed. */
internal data class DescriptionCallEvent(
    val load: DescriptionLoadEvent,
    val call: LuaFunctionCall,
    val domain: DomainKind,
) {
    val virtualFile: VirtualFile get() = load.virtualFile
}
