package io.xmake.lang.xmake.analysis.scopes

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.analysis.scopes.model.DomainEvidenceSource
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.toDescriptionEndKeywordOrNull

/** Resolve structural calls from region offsets without retaining PSI in the scope model. */
internal object DomainRegionCalls {

    data class ClosedScope(val opening: LuaFunctionCall, val closing: LuaFunctionCall)

    fun closedScopes(file: PsiFile): Sequence<ClosedScope> =
        file.xmakeScopes().regions.asSequence()
            .filter { it.evidenceSource == DomainEvidenceSource.PARSED }
            .mapNotNull { region ->
                val opening = opening(file, region) ?: return@mapNotNull null
                val closing = closing(file, region) ?: return@mapNotNull null
                ClosedScope(opening, closing)
            }

    /** The call that opens [region], `target("core")`; null where no call starts there. */
    fun opening(file: PsiFile, region: DomainRegion): LuaFunctionCall? {
        val start = region.rangeStartOffset ?: return null
        if (start < 0) return null
        val leaf = file.findElementAt(start) ?: return null
        return PsiTreeUtil.getParentOfType(leaf, LuaFunctionCall::class.java, false)
            ?.takeIf { it.textRange.startOffset == start }
    }

    /** The `<kind>_end()` call that closes [region]; null where the region is still open or ends
     *  without its closing call. */
    fun closing(file: PsiFile, region: DomainRegion): LuaFunctionCall? {
        val end = region.rangeEndOffset ?: return null
        if (end <= 0) return null
        val keyword = closingKeyword(region) ?: return null
        val leaf = file.findElementAt(end - 1) ?: return null
        val call = PsiTreeUtil.getParentOfType(leaf, LuaFunctionCall::class.java, false) ?: return null
        if (call.textRange.endOffset != end || call.calleeName != keyword) return null
        return call.takeIf { file.scopeRegions().bindings.isUnshadowedCandidate(it) }
    }

    /** The name the opening call gives the scope, `core` for `target("core")`; null where the
     *  first argument is anything but a plain string. */
    fun declaredName(opening: LuaFunctionCall): String? =
        LuaCallArgumentShapes.firstStaticStringArgument(opening)?.takeIf { it.isNotBlank() }

    private fun closingKeyword(region: DomainRegion): String? = when {
        region.domain == DomainKind.CONFIGURATION -> region.configurationScopeKind?.toDescriptionEndKeywordOrNull()
        region.domain == DomainKind.DESCRIPTION && region.root is DomainRoot.Namespace ->
            DescriptionScopeCallClassifier.NAMESPACE_END_NAME
        else -> null
    }
}

/** The names of the two calls that open and close one scope. */
internal data class ScopePair(val opening: TextRange, val closing: TextRange)

internal object ScopePairs {

    /** Match the caret on either name or immediately after it. */
    fun at(file: PsiFile, offset: Int): ScopePair? =
        DomainRegionCalls.closedScopes(file)
            .mapNotNull { (opening, closing) ->
                val start = opening.calledFunction ?: return@mapNotNull null
                val end = closing.calledFunction ?: return@mapNotNull null
                ScopePair(start.textRange, end.textRange)
            }
            .firstOrNull { pair -> pair.touches(offset) }

    private fun ScopePair.touches(offset: Int): Boolean =
        opening.containsOffset(offset) || closing.containsOffset(offset) ||
            offset == opening.endOffset || offset == closing.endOffset
}

internal data class ScopeClosingLabel(val opensAt: Int, val closesAt: Int, val name: String)

internal object ScopeClosingLabels {

    /** Label only statically named scopes, after any trailing semicolon. */
    fun inFile(file: PsiFile): List<ScopeClosingLabel> =
        DomainRegionCalls.closedScopes(file).mapNotNull { (opening, closing) ->
            val name = DomainRegionCalls.declaredName(opening) ?: return@mapNotNull null
            val end = closing.textRange.endOffset
            ScopeClosingLabel(
                opensAt = opening.textRange.startOffset,
                closesAt = if (file.text.startsWith(";", end)) end + 1 else end,
                name = name,
            )
        }.toList()
}
