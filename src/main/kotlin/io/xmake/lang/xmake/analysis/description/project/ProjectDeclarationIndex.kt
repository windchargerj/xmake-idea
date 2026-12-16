package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.util.CachedValue
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationSite
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.ResolvedReference
import io.xmake.lang.xmake.analysis.location.storedFileOrNull
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME

/** Repeated loads share the same PSI but may give each string a different namespace. */
internal class ProjectDeclarationIndex internal constructor(
    val loads: List<DescriptionLoadEvent>,
    val declarationSites: List<DeclarationSite>,
    val references: List<ReferenceOccurrence>,
) {

    /** One possible caller scope for a reference, including any inherited namespace and its resolved declaration. */
    internal data class ScopedReference(
        val kind: String,
        val namespacePath: List<String>,
        val content: String,
        val string: LuaString,
        val source: VirtualFile?,
        val load: DescriptionLoadEvent,
        val resolvedSite: DeclarationSite?,
    ) {
        val lookup: NameLookup
            get() = NameLookup(kind, namespacePath, content)

        val resolvedKey: DeclarationKey?
            get() = resolvedSite?.key
    }

    /** One reference in one load. The scopes must agree for the reference to resolve. */
    internal data class ReferenceOccurrence(
        val string: LuaString,
        val source: VirtualFile?,
        val load: DescriptionLoadEvent,
        val alternatives: List<ScopedReference>,
        val resolvedSite: DeclarationSite?,
    ) {
        val resolvedKey: DeclarationKey?
            get() = resolvedSite?.key
    }

    val firstByKey: Map<DeclarationKey, DeclarationSite> = declarationSites.firstDeclarationByKey()
    val declarationKeys: Set<DeclarationKey> = firstByKey.keys
    val scopedReferences: List<ScopedReference> = references.flatMap { it.alternatives }
    val resolvedReferences: List<ResolvedReference> = references.mapNotNull { reference ->
        val target = reference.resolvedKey ?: return@mapNotNull null
        ResolvedReference(target, reference.string, reference.source)
    }.distinct()

    private val loadedSources = loads.mapTo(HashSet()) { it.virtualFile }
    private val declarationsByString = StringSites(declarationSites, DeclarationSite::string, DeclarationSite::source)
    private val referencesByString = StringSites(references, ReferenceOccurrence::string, ReferenceOccurrence::source)
    private val renameImpacts = RenameImpactCache()

    fun declarationSitesOf(key: DeclarationKey): List<DeclarationSite> =
        declarationSites.filter { it.key == key }

    fun declarationSitesFor(string: LuaString): List<DeclarationSite> = declarationsByString[string]

    fun declarationKeyFor(string: LuaString): DeclarationKey? {
        val sites = declarationSitesFor(string)
        if (sites.isNotEmpty()) return sites.commonTarget { it.key }

        // In a loaded file the trace already excluded unreachable declarations.
        val source = sourceOf(string)
        if (source != null && source in loadedSources) return null
        return DeclarationIndexer.localDeclarationKeyFor(string)
    }

    fun referenceOccurrencesFor(string: LuaString): List<ReferenceOccurrence> = referencesByString[string]

    fun isReferenceString(string: LuaString): Boolean =
        referenceOccurrencesFor(string).isNotEmpty() || DeclarationIndexer.localLookupsFor(string) != null

    fun resolvedKeyFor(string: LuaString): DeclarationKey? {
        val occurrences = referenceOccurrencesFor(string)
        if (occurrences.isNotEmpty()) {
            return occurrences.commonTarget { occurrence ->
                if (occurrence.alternatives.isEmpty()) null else occurrence.resolvedKey
            }
        }

        val lookups = DeclarationIndexer.localLookupsFor(string) ?: return null
        return lookups.commonTarget { it.resolveIn(declarationKeys) }
    }

    fun resolvedSiteFor(string: LuaString): DeclarationSite? =
        resolvedKeyFor(string)?.let(firstByKey::get)

    fun renameImpact(key: DeclarationKey, newName: String): RenameImpact =
        renameImpacts.impactFor(declarationKeys, references, key, newName)

    internal val renameImpactCacheSize: Int get() = renameImpacts.size

    companion object {
        private val KEY = Key.create<CachedValue<ProjectDeclarationIndex>>("xmake.description.project.index")

        val referenceApis: Set<String> get() = DeclarationIndexer.referenceApis

        fun referencedKind(calleeName: String, scopeKind: String?): String? =
            DeclarationIndexer.referencedKind(calleeName, scopeKind)

        private val EMPTY = ProjectDeclarationIndex(emptyList(), emptyList(), emptyList())

        /** The declaration call containing [string], when [string] is its complete first static
         *  argument. */
        internal fun declarationCallOf(string: LuaString): LuaFunctionCall? =
            DeclarationIndexer.declarationCallOf(string)

        /** The shared index for the project description [place] belongs to. Its cached value is
         *  stored on the root `xmake.lua` PSI file, including the editor's unsaved PSI. */
        fun forPlace(place: PsiElement): ProjectDeclarationIndex {
            val placeFile = place.storedFileOrNull() ?: return EMPTY
            val project = placeFile.project
            if (project.isDisposed) return EMPTY

            val rootSource = DescriptionFiles.rootDirectory(place)?.findChild(XMAKE_LUA_FILE_NAME)
            val cacheFile = when {
                rootSource == null -> placeFile
                rootSource == placeFile.virtualFile -> placeFile
                else -> PsiManager.getInstance(project).findFile(rootSource) ?: placeFile
            }
            if (!cacheFile.isValid) return EMPTY

            return CachedValuesManager.getCachedValue(cacheFile, KEY) {
                ProgressManager.checkCanceled()
                val trace = DescriptionFiles.executionTrace(cacheFile) ?: DescriptionExecutionTrace.EMPTY
                CachedValueProvider.Result.create(
                    DeclarationIndexer.build(trace),
                    PsiModificationTracker.MODIFICATION_COUNT,
                    VirtualFileManager.VFS_STRUCTURE_MODIFICATIONS,
                    project.xmakeApi.apiModificationTracker,
                )
            }
        }
    }
}

internal fun List<DeclarationSite>.firstDeclarationByKey(): Map<DeclarationKey, DeclarationSite> =
    buildMap {
        for (site in this@firstDeclarationByKey) putIfAbsent(site.key, site)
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
