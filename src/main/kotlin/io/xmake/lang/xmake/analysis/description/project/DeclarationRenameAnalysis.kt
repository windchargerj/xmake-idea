package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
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
            if (alternatives.isEmpty()) continue
            val string = occurrences.first().string
            val content = LuaStaticStringLiterals.exactUnescapedStaticContentText(string) ?: continue
            val before = alternatives.commonTarget { it.resolvedKey }

            if (before == key) {
                val rewritten = alternatives.commonTarget {
                    it.lookup.rewrittenForRename(newName).resolveIn(keysAfterRename)
                }
                if (rewritten != renamed) invalidated += content
                continue
            }

            // Other strings keep their spelling. A capture can also be ambiguous across callers.
            val after = alternatives.map { it.lookup.resolveIn(keysAfterRename) }
            if (after.all { it == renamed }) captured += content
            val hadNoCommonTarget = alternatives.size > 1 && before == null
            if (hadNoCommonTarget && (alternatives.any { it.resolvedKey == key } || renamed in after)) {
                ambiguous += content
            }
        }
        return RenameImpact(captured.toList(), invalidated.toList(), ambiguous.toList())
    }

    private data class ReferenceLocation(val source: VirtualFile?, val range: TextRange)
}

/** A bounded LRU for results from one immutable index snapshot. */
internal class RenameImpactCache(
    private val declarationKeys: Set<DeclarationKey>,
    private val references: List<ReferenceOccurrence>,
) {

    private class Cache : LinkedHashMap<Request, RenameImpact>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Request, RenameImpact>): Boolean =
            size > MAX_ENTRIES
    }

    private val cache = Cache()
    val size: Int get() = cache.size

    fun impactFor(key: DeclarationKey, newName: String): RenameImpact = synchronized(cache) {
        cache.getOrPut(Request(key, newName)) {
            DeclarationRenameAnalysis.compute(declarationKeys, references, key, newName)
        }
    }

    private data class Request(
        val key: DeclarationKey,
        val newName: String,
    )

    private companion object {
        /** One editor rename asks a handful of names; 128 is comfortably above real use. */
        const val MAX_ENTRIES = 128
    }
}
