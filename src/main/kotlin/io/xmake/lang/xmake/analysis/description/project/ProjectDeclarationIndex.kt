package io.xmake.lang.xmake.analysis.description.project

import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationSite

/** Repeated loads share the same PSI but may give each string a different namespace. */
internal class ProjectDeclarationIndex(
    loads: List<FileLoad>,
    val declarationSites: List<DeclarationSite>,
    referenceExecutions: List<ReferenceExecution>,
    uncertainNames: Set<LuaString> = emptySet(),
) {

    /** One call can have several possible scopes, or none we can reliably identify. */
    internal class ReferenceExecution(
        val string: LuaString,
        val source: VirtualFile,
        val lookups: List<NameLookup>,
    )

    /** One string can run in several namespaces or scopes. Only a unanimous target is safe to edit. */
    internal class ReferenceSite(
        executions: List<ReferenceExecution>,
        declarationKeys: Set<DeclarationKey>,
        uncertainNames: Set<LuaString>,
    ) {
        val string = executions.first().string
        val source = executions.first().source

        // Rename needs even the lookups that failed or disagreed within a single execution.
        val targetsByLookup = buildMap<NameLookup, DeclarationKey?>(1) {
            for (execution in executions) {
                for (lookup in execution.lookups) {
                    if (lookup !in this) put(lookup, lookup.resolveIn(declarationKeys))
                }
            }
        }

        // A Lua use or an execution without lookups makes this string unsafe to edit,
        // even when another execution contributed a valid Xmake lookup.
        val hasUncertainUse = string in uncertainNames
        val commonTarget = if (hasUncertainUse) null else targetsByLookup.values.commonTarget { it }

        // One unresolved lookup can be captured by a rename without being ambiguous.
        val isAmbiguous = when (targetsByLookup.size) {
            0 -> false
            1 -> hasUncertainUse
            else -> commonTarget == null
        }
    }

    private val declarationsByKey = declarationSites.groupBy { it.key }
    val declarationKeys: Set<DeclarationKey> = declarationsByKey.keys

    // A plain Lua include can have an on-demand PSI file with no virtual file of its own.
    private val sourceFiles = loads.associate { it.source.psi to it.virtualFile }
    private val loadedSources = sourceFiles.values.toHashSet()
    private data class SourceRange(val source: VirtualFile, val range: TextRange)

    private fun location(string: LuaString): SourceRange? {
        val file = string.containingFile ?: return null
        val source = sourceFiles[file] ?: file.virtualFile ?: file.originalFile.virtualFile ?: return null
        return SourceRange(source, string.textRange)
    }

    private val declarationTargets = declarationSites
        .groupBy { location(it.string) }
        .mapValues { (_, sites) ->
            sites.commonTarget { if (it.string in uncertainNames) null else it.key }
        }

    // Resolve only after seeing all declarations, including those in later loads.
    private val references = referenceExecutions
        .groupBy { SourceRange(it.source, it.string.textRange) }
        .mapValues { (_, executions) -> ReferenceSite(executions, declarationKeys, uncertainNames) }
    private val referencesByTarget by lazy { references.values.groupBy { it.commonTarget } }

    private val renameImpacts = RenameImpactCache { key, newName ->
        DeclarationRenameAnalysis.compute(this, key, newName)
    }

    fun declarationSitesOf(key: DeclarationKey): List<DeclarationSite> =
        declarationsByKey[key].orEmpty()

    fun declarationKeyFor(string: LuaString): DeclarationKey? {
        val position = location(string)
        // A missing or uncertain declaration in a traced file must not fall back to its spelling.
        if (position != null && position.source in loadedSources) return declarationTargets[position]
        return DeclarationIndexer.localDeclarationKeyFor(string)
    }

    val referenceSites: Collection<ReferenceSite> get() = references.values

    private fun referenceAt(string: LuaString): ReferenceSite? = location(string)?.let(references::get)

    fun referencesTo(key: DeclarationKey): List<ReferenceSite> =
        referencesByTarget[key].orEmpty()

    fun isReferenceString(string: LuaString): Boolean {
        val site = referenceAt(string) ?: return DeclarationIndexer.localLookupsFor(string) != null
        return site.targetsByLookup.isNotEmpty()
    }

    fun navigationTarget(string: LuaString): DeclarationSite? {
        val site = referenceAt(string)
        val target = if (site != null) {
            site.commonTarget
        } else {
            DeclarationIndexer.localLookupsFor(string)?.commonTarget { it.resolveIn(declarationKeys) }
        } ?: return null
        return declarationsByKey[target]?.first()
    }

    fun renameImpact(key: DeclarationKey, newName: String): RenameImpact =
        renameImpacts.impactFor(key, newName)

    companion object {
        private val EMPTY = ProjectDeclarationIndex(emptyList(), emptyList(), emptyList())

        fun forPlace(place: PsiElement): ProjectDeclarationIndex =
            DescriptionModel.withModel(place) { it.declarations } ?: EMPTY
    }
}
