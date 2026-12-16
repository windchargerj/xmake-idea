package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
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
        index: ProjectDeclarationIndex,
        key: DeclarationKey,
        newName: String,
    ): RenameImpact {
        val renamed = key.copy(name = newName)
        val keysAfterRename = index.declarationKeys.mapTo(linkedSetOf()) { if (it == key) renamed else it }
        val captured = linkedSetOf<String>()
        val invalidated = linkedSetOf<String>()
        val ambiguous = linkedSetOf<String>()

        // A separate, unambiguous declaration may reopen an object also declared by a shared include.
        for (site in index.declarationSitesOf(key)) {
            if (index.declarationKeyFor(site.string) != key) ambiguous += site.content
        }

        for (site in index.referenceSites) {
            ProgressManager.checkCanceled()
            val lookups = site.targetsByLookup.keys
            val content = lookups.firstOrNull()?.content ?: continue

            if (site.commonTarget == key) {
                val stillRefersToRenamed = lookups.all {
                    it.rewrittenForRename(newName).resolveIn(keysAfterRename) == renamed
                }
                if (!stillRefersToRenamed) invalidated += content
                continue
            }

            // Other strings keep their spelling. A capture can also be ambiguous across callers.
            var allCaptured = !site.hasUnknownScope
            var touchesRename = false
            for ((lookup, before) in site.targetsByLookup) {
                val after = lookup.resolveIn(keysAfterRename)
                if (after != renamed) allCaptured = false
                if (before == key || after == renamed) touchesRename = true
            }
            if (allCaptured) captured += content
            if (site.isAmbiguous && touchesRename) ambiguous += content
        }
        return RenameImpact(captured.toList(), invalidated.toList(), ambiguous.toList())
    }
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
