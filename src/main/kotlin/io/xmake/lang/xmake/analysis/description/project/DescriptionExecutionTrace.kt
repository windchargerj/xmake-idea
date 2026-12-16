package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.catalog.api.DomainKind

/** One global declaration a description file executes, in the project's execution order. */
internal data class DescriptionGlobalDeclaration(
    val name: String,
    val identifier: PsiElement,
    val eventIndex: Int,
)

/** A point in one load's execution at which the global-declaration event count reaches
 *  [eventIndex]. */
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

    /** Several writes can share one call site. Keep the furthest event reached at [offset]. */
    internal fun eventIndexAt(offset: Int): Int {
        var reached = entryEvent
        for (checkpoint in timeline) {
            if (checkpoint.endOffset <= offset) reached = maxOf(reached, checkpoint.eventIndex)
        }
        return reached
    }
}

/** The write selected by a cross-file name lookup. */
internal data class ActiveGlobalDeclaration(
    val file: DescriptionSource,
    val declaration: DescriptionGlobalDeclaration,
)

/** One global declaration on the project's execution timeline. */
internal data class GlobalWriteEvent(
    val file: DescriptionSource,
    val declaration: DescriptionGlobalDeclaration,
)

/** [files] keeps first-load order. [loads] and [globalWrites] retain every execution. */
internal data class DescriptionExecutionTrace(
    val files: List<DescriptionSource>,
    val loads: List<DescriptionLoadEvent>,
    private val globalWrites: List<GlobalWriteEvent>,
    val executedCalls: List<DescriptionCallEvent>,
) {
    fun activeGlobalDeclaration(
        placeSource: VirtualFile?,
        offset: Int,
        name: String,
    ): ActiveGlobalDeclaration? =
        crossFileWritesBefore(placeSource, offset)
            .filter { it.declaration.name == name }
            .maxByOrNull { it.declaration.eventIndex }
            ?.let { ActiveGlobalDeclaration(it.file, it.declaration) }

    /** Completion presents the latest write to each name in execution order. */
    fun globalDeclarationsBefore(
        placeSource: VirtualFile?,
        offset: Int,
    ): List<DescriptionGlobalDeclaration> =
        crossFileWritesBefore(placeSource, offset)
            .map { it.declaration }
            .groupBy { it.name }
            .values
            .map { writes -> writes.maxBy { it.eventIndex } }
            .sortedBy { it.eventIndex }

    private fun crossFileWritesBefore(placeSource: VirtualFile?, offset: Int): Sequence<GlobalWriteEvent> {
        // A single editor position represents every load. Later loads must not leak writes
        // into earlier ones. Outside the trace the whole timeline is available.
        val reached = loads.asSequence()
            .filter { it.virtualFile == placeSource }
            .minOfOrNull { it.eventIndexAt(offset) }
            ?: Int.MAX_VALUE

        // Lua's lexical resolver handles declarations in the current file.
        return globalWrites.asSequence().filter { it.file.virtualFile != placeSource && it.declaration.eventIndex <= reached }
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
