package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import io.xmake.lang.xmake.analysis.description.project.ProjectDeclarationIndex.ReferenceOccurrence
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey

/** The rename consequences of changing one declared object's short name to a new one. */
internal data class RenameImpact(
    val captured: List<String>,
    val invalidated: List<String>,
    val ambiguous: List<String>,
)

/** Computes rename consequences from one immutable index snapshot without mutating it. */
internal object DeclarationRenameAnalysis {

    fun compute(
        declarationKeys: Set<DeclarationKey>,
        references: List<ReferenceOccurrence>,
        key: DeclarationKey,
        newName: String,
    ): RenameImpact {
        val renamed = key.copy(name = newName)
        val keysAfterRename = declarationKeys.mapTo(linkedSetOf()) { if (it == key) renamed else it }
        val captured = linkedSetOf<String>()
        val invalidated = linkedSetOf<String>()
        val ambiguous = linkedSetOf<String>()

        // One physical edit affects every load of the same string.
        val byLocation = references.groupBy { ReferenceLocation(it.source, it.string.textRange) }
        for (occurrences in byLocation.values) {
            ProgressManager.checkCanceled()
            val alternatives = occurrences.flatMap { it.alternatives }.distinctBy { it.lookup }
            val content = alternatives.firstOrNull()?.lookup?.content ?: continue
            // Flattening the lookups loses executions with an unknown environment.
            val before = occurrences.commonTarget { it.resolvedKey }

            if (before == key) {
                val rewritten = alternatives.commonTarget {
                    it.lookup.rewrittenForRename(newName).resolveIn(keysAfterRename)
                }
                if (rewritten != renamed) invalidated += content
                continue
            }

            // Other strings keep their spelling. A capture can also be ambiguous across callers.
            val after = alternatives.map { it.lookup.resolveIn(keysAfterRename) }
            val unknown = occurrences.any { it.alternatives.isEmpty() }
            if (!unknown && after.all { it == renamed }) captured += content
            val hadNoCommonTarget = before == null && (unknown || alternatives.size > 1)
            if (hadNoCommonTarget && (alternatives.any { it.resolvedKey == key } || renamed in after)) {
                ambiguous += content
            }
        }
        return RenameImpact(captured.toList(), invalidated.toList(), ambiguous.toList())
    }

    private data class ReferenceLocation(val source: VirtualFile, val range: TextRange)
}

/** A bounded LRU for results from one immutable index snapshot. */
internal class RenameImpactCache(
    private val compute: (key: DeclarationKey, newName: String) -> RenameImpact,
) {

    private val impacts = object : LinkedHashMap<Request, RenameImpact>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Request, RenameImpact>): Boolean =
            size > MAX_ENTRIES
    }

    fun impactFor(key: DeclarationKey, newName: String): RenameImpact = synchronized(impacts) {
        impacts.getOrPut(Request(key, newName)) { compute(key, newName) }
    }

    private data class Request(
        val key: DeclarationKey,
        val newName: String,
    )

    companion object {
        /** Maximum number of recent rename previews retained per project snapshot. */
        const val MAX_ENTRIES = 128
    }
}
