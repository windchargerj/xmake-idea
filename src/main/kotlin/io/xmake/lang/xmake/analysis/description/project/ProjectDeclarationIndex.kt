package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.description.project.DeclarationIndexer.PendingReference
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationSite
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.ResolvedReference

/** Repeated loads share the same PSI but may give each string a different namespace. */
internal class ProjectDeclarationIndex(
    loads: List<FileLoad>,
    val declarationSites: List<DeclarationSite>,
    pendingReferences: List<PendingReference>,
    private val uncertainDeclarations: Set<LuaString> = emptySet(),
) {

    /** A caller determines how a name is looked up, even when it has no matching declaration. */
    internal data class ScopedReference(
        val lookup: NameLookup,
        val resolvedKey: DeclarationKey?,
    )

    /** An empty list records an execution with no reliable lookup. It still prevents other
     *  executions of the same string from deciding the navigation target on their own. */
    internal data class ReferenceOccurrence(
        val string: LuaString,
        val load: FileLoad,
        val alternatives: List<ScopedReference>,
    ) {
        val source: VirtualFile get() = load.virtualFile
        val resolvedKey: DeclarationKey? = alternatives.commonTarget { it.resolvedKey }
    }

    private val firstDeclarationByKey = buildMap {
        for (site in declarationSites) putIfAbsent(site.key, site)
    }
    val declarationKeys: Set<DeclarationKey> = firstDeclarationByKey.keys

    // add_deps can name a target declared in a later load.
    private val occurrences = pendingReferences.map { it.resolve(declarationKeys) }
    val resolvedReferences: List<ResolvedReference> = occurrences.mapNotNull { reference ->
        val target = reference.resolvedKey ?: return@mapNotNull null
        ResolvedReference(target, reference.string, reference.source)
    }.distinct()

    private val loadedSources = loads.mapTo(HashSet()) { it.virtualFile }
    private val declarationsByString = StringSites(declarationSites, DeclarationSite::string, DeclarationSite::source)
    private val referencesByString = StringSites(occurrences, ReferenceOccurrence::string, ReferenceOccurrence::source)
    private val renameImpacts = RenameImpactCache { key, newName ->
        DeclarationRenameAnalysis.compute(declarationKeys, occurrences, key, newName)
    }

    fun declarationSitesOf(key: DeclarationKey): List<DeclarationSite> =
        declarationSites.filter { it.key == key }

    fun declarationKeyFor(string: LuaString): DeclarationKey? {
        val sites = declarationsByString[string]
        if (sites.isNotEmpty()) {
            // A known execution may declare a real object without making this spelling
            // safe to rename across every load of the same source.
            return sites.commonTarget { if (it.string in uncertainDeclarations) null else it.key }
        }

        // In a loaded file the trace already excluded unreachable declarations.
        val source = sourceOf(string)
        if (source != null && source in loadedSources) return null
        return DeclarationIndexer.localDeclarationKeyFor(string)
    }

    fun isReferenceString(string: LuaString): Boolean {
        val references = referencesByString[string]
        if (references.isNotEmpty()) return references.any { it.alternatives.isNotEmpty() }
        return DeclarationIndexer.localLookupsFor(string) != null
    }

    fun resolvedSiteFor(string: LuaString): DeclarationSite? {
        val references = referencesByString[string]
        val target = if (references.isNotEmpty()) {
            references.commonTarget { it.resolvedKey }
        } else {
            DeclarationIndexer.localLookupsFor(string)?.commonTarget { it.resolveIn(declarationKeys) }
        }
        return target?.let(firstDeclarationByKey::get)
    }

    fun renameImpact(key: DeclarationKey, newName: String): RenameImpact =
        renameImpacts.impactFor(key, newName)

    companion object {
        private val EMPTY = ProjectDeclarationIndex(emptyList(), emptyList(), emptyList())

        fun forPlace(place: PsiElement): ProjectDeclarationIndex =
            DescriptionModel.forPlace(place)?.declarations ?: EMPTY
    }
}

/** A plain Lua include may be parsed on demand. Match its source range only if PSI lookup misses. */
private class StringSites<T>(
    sites: List<T>,
    stringOf: (T) -> LuaString,
    sourceOfSite: (T) -> VirtualFile?,
) {
    private data class SourceRange(val source: VirtualFile, val range: TextRange)

    private val byString = sites.groupBy(stringOf)
    private val byRange = sites.groupBy { site ->
        sourceOfSite(site)?.let { SourceRange(it, stringOf(site).textRange) }
    }

    operator fun get(string: LuaString): List<T> {
        byString[string]?.let { return it }
        val source = sourceOf(string) ?: return emptyList()
        return byRange[SourceRange(source, string.textRange)].orEmpty()
    }
}

internal fun sourceOf(string: LuaString): VirtualFile? {
    val file = string.containingFile ?: return null
    return file.virtualFile ?: file.originalFile.virtualFile
}
