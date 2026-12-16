package io.xmake.lang.xmake.analysis.scopes

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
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

/** Collect ranges separately from the control flow. Sibling branches share the output, never
 *  the open ranges. The enclosing walk already covers their unchanged prefix. */
internal class ScopeRegions(
    file: PsiFile,
    scopeKinds: Collection<String>,
    val bindings: DescriptionBindings,
) {
    private val fileIdentity = file.semanticFileIdentity()
    private val fileLength = file.textLength
    private val entryInputs = mutableMapOf<LuaStatement, DescriptionScopeFlow>()
    private val regions = mutableListOf<DomainRegion>()
    private val callerDependent = mutableMapOf<DomainRegion, DescriptionScopeFlow>()
    private val issues = mutableListOf<DescriptionScopeIssue>()
    private val scripts = mutableListOf<PsiScriptContextRegion>()

    private val functions = mutableListOf<LuaFunctionBody>()
    val callingScopes = FunctionScopePropagation(
        file, functions, regions, callerDependent, entryInputs, scopeKinds, bindings,
    )

    init {
        add(0, fileLength, ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
    }

    fun inputFor(call: LuaFunctionCall, current: DescriptionScopeFlow): DescriptionScopeFlow =
        entryInputs.forArgument(call) ?: current

    private data class OpenRegion(val start: Int, val flow: DescriptionScopeFlow)

    inner class Cursor(
        private val initial: DescriptionScopeFlow = DescriptionScopeFlow.global,
        val conditional: Boolean = false,
    ) {
        private val open = ArrayDeque<OpenRegion>()
        val flow: DescriptionScopeFlow get() = open.lastOrNull()?.flow ?: initial

        // Keep the opening range intact for structural features. Lua evaluates the
        // arguments in the incoming flow, then invokes the body in the new scope.
        fun enter(statement: LuaStatement, next: DescriptionScopeFlow) {
            entryInputs[statement] = flow
            moveTo(next, statement.textRange.startOffset)
        }

        fun moveTo(next: DescriptionScopeFlow, offset: Int) {
            if (flow.samePaths(next)) return
            while (open.isNotEmpty()) {
                val current = open.last()
                if (next.retains(current.flow, current.start)) break
                close(offset)
            }
            if (!flow.samePaths(next)) open.addLast(OpenRegion(offset, next))
        }

        fun finish(end: Int) {
            while (open.isNotEmpty()) close(end)
        }

        private fun close(end: Int) {
            val (start, state) = open.removeLast()
            // A join exactly at EOF is still a queryable position for completion.
            if (start == end && end != fileLength) return
            val region = add(start, end, state.lookupView(), state.evidence)
            if (state.inheritsCaller) callerDependent[region] = state
        }

        fun reportIssue(callee: PsiElement, message: String) {
            // A branch that may never run cannot prove a pairing error.
            if (conditional) return
            val range = callee.textRange
            issues += DescriptionScopeIssue(
                severity = DescriptionScopeIssue.Severity.ERROR,
                message = message,
                location = fileIdentity.toSemanticLocation(range.startOffset, range.endOffset)
            )
        }
    }

    private fun add(
        start: Int,
        end: Int,
        view: ApiLookupView,
        evidence: DomainEvidenceSource = DomainEvidenceSource.PARSED,
    ): DomainRegion =
        DomainRegion(fileIdentity.toSemanticLocation(start, end), view, evidence).also { regions += it }

    fun localFunction(body: LuaFunctionBody, block: PsiElement) {
        functions += body
        scripts += PsiScriptContextRegion.from(body.textRange, block)
    }

    fun script(range: TextRange, block: PsiElement, view: ApiLookupView) {
        scripts += PsiScriptContextRegion.from(range, block)
        add(range.startOffset, range.endOffset, view)
    }

    val snapshot: PsiScopeSnapshot by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val resolved = callingScopes.resolveRegions()
        val sortedScripts = scripts.sortedBy { it.range.startOffset }
        val scope = FileScope(
            fileIdentity = fileIdentity,
            regions = resolved.sortedWith(compareBy({ it.rangeStartOffset ?: 0 }, { it.rangeEndOffset ?: 0 })),
            scriptSearchRootRanges = sortedScripts.map { TextSpan(it.range.startOffset, it.range.endOffset) },
            issues = issues.sortedBy { it.location?.rangeStartOffset ?: 0 }
        )
        PsiScopeSnapshot(scope, sortedScripts, callingScopes.argumentViews())
    }
}

internal fun FileIdentity.toSemanticLocation(startOffset: Int, endOffset: Int): SemanticLocation =
    SemanticLocation(
        fileIdentity = this,
        offset = startOffset,
        rangeStartOffset = startOffset,
        rangeEndOffset = endOffset
    )
