package io.xmake.lang.xmake.analysis.scopes

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.location.semanticFileIdentity
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue
import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation
import io.xmake.lang.xmake.language.source.TextSpan

/** Completed file structure. Cross-file calls can inspect it without resolving another snapshot. */
internal class ScopeRegions(
    val file: PsiFile,
    val fileIdentity: FileIdentity,
    val scopeKinds: Collection<String>,
    val bindings: DescriptionBindings,
    val functions: List<LuaFunctionBody>,
    val regions: List<DomainRegion>,
    val callerDependent: Map<DomainRegion, DescriptionScopeFlow>,
    val entryInputs: Map<LuaStatement, DescriptionScopeFlow>,
    private val scripts: List<PsiScriptContextRegion>,
    private val issues: List<DescriptionScopeIssue>,
) {
    val propagation by lazy(LazyThreadSafetyMode.PUBLICATION) { FunctionScopePropagation(this) }

    val snapshot: PsiScopeSnapshot by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val resolved = propagation.resolveRegions()
        val sortedScripts = scripts.sortedBy { it.range.startOffset }
        val scope = FileScope(
            fileIdentity = fileIdentity,
            regions = resolved.sortedWith(compareBy({ it.rangeStartOffset ?: 0 }, { it.rangeEndOffset ?: 0 })),
            scriptSearchRootRanges = sortedScripts.map { TextSpan(it.range.startOffset, it.range.endOffset) },
            issues = issues.sortedBy { it.location?.rangeStartOffset ?: 0 }
        )
        PsiScopeSnapshot(scope, sortedScripts, propagation.resolvedEntryInputs())
    }
}

/** Owned by a single file walk. Each branch has its own open ranges. */
internal class ScopeRegionCollector(private val file: PsiFile) {
    val entryInputs = mutableMapOf<LuaStatement, DescriptionScopeFlow>()
    private val fileIdentity = file.semanticFileIdentity()
    private val fileLength = file.textLength
    private val regions = mutableListOf<DomainRegion>()
    private val callerDependent = mutableMapOf<DomainRegion, DescriptionScopeFlow>()
    private val issues = mutableListOf<DescriptionScopeIssue>()
    private val scripts = mutableListOf<PsiScriptContextRegion>()
    private val functions = mutableListOf<LuaFunctionBody>()

    init {
        add(0, fileLength, ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
    }

    private data class OpenRegion(val start: Int, val flow: DescriptionScopeFlow)

    inner class OpenRanges(private val initial: DescriptionScopeFlow) {
        private val open = ArrayDeque<OpenRegion>()

        fun moveTo(next: DescriptionScopeFlow, offset: Int): DescriptionScopeFlow {
            while (open.isNotEmpty()) {
                val current = open.last()
                if (next.retains(current.flow, current.start)) break
                close(offset)
            }
            val enclosing = open.lastOrNull()?.flow ?: initial
            if (enclosing.samePaths(next)) return enclosing
            open.addLast(OpenRegion(offset, next))
            return next
        }

        fun finish(end: Int) {
            while (open.isNotEmpty()) close(end)
        }

        private fun close(end: Int) {
            val (start, state) = open.removeLast()
            // A join exactly at EOF is still a queryable position for completion.
            if (start == end && end != fileLength) return
            val region = add(start, end, state.lookupView, state.evidence)
            if (state.inheritedFrom != null) callerDependent[region] = state
        }
    }

    fun reportIssue(callee: PsiElement, message: String) {
        val range = callee.textRange
        issues += DescriptionScopeIssue(
            severity = DescriptionScopeIssue.Severity.ERROR,
            message = message,
            location = fileIdentity.toSemanticLocation(range.startOffset, range.endOffset)
        )
    }

    private fun add(
        start: Int,
        end: Int,
        view: ApiLookupView,
        evidence: DomainEvidenceSource = DomainEvidenceSource.PARSED,
    ): DomainRegion =
        DomainRegion(fileIdentity.toSemanticLocation(start, end), view, evidence).also { regions += it }

    fun localFunction(body: LuaFunctionBody, block: PsiElement, initial: DescriptionScopeFlow, definition: ApiLookupView) {
        val range = body.textRange
        functions += body
        scripts += PsiScriptContextRegion.from(range, block)
        // The definition is only a fallback for completion. Calls here depend on this function
        // until an entry in the body supplies a different environment.
        val region = add(range.startOffset, range.endOffset, definition)
        callerDependent[region] = initial
    }

    fun script(range: TextRange, block: PsiElement, view: ApiLookupView) {
        scripts += PsiScriptContextRegion.from(range, block)
        add(range.startOffset, range.endOffset, view)
    }

    // Transfer the completed collections without duplicating every range in large files.
    fun build(scopeKinds: Collection<String>, bindings: DescriptionBindings): ScopeRegions =
        ScopeRegions(
            file = file,
            fileIdentity = fileIdentity,
            scopeKinds = scopeKinds,
            bindings = bindings,
            functions = functions,
            regions = regions,
            callerDependent = callerDependent,
            entryInputs = entryInputs,
            scripts = scripts,
            issues = issues,
        )
}

internal fun FileIdentity.toSemanticLocation(startOffset: Int, endOffset: Int): SemanticLocation =
    SemanticLocation(
        fileIdentity = this,
        offset = startOffset,
        rangeStartOffset = startOffset,
        rangeEndOffset = endOffset
    )
