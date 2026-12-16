package io.xmake.lang.xmake.analysis.scopes

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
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

    fun at(file: PsiFile, offset: Int): ScopePair? {
        val name = nameAt(file, offset) ?: return null
        val call = name.parent as? LuaFunctionCall ?: return null
        val range = call.textRange
        if (range.startOffset != name.textOffset || call.calledFunction !== name) return null
        if (!DescriptionScopeCallClassifier.isStructural(name.name, projectScopeKinds(file))) return null

        // Only a region with this exact boundary can own the call. Check the closing
        // keyword and its binding even when the caret is already on the closing call.
        for (region in file.xmakeScopes().regions) {
            val opens = region.rangeStartOffset == range.startOffset
            if (!opens && region.rangeEndOffset != range.endOffset) continue
            if (region.evidenceSource != DomainEvidenceSource.PARSED) continue
            val closing = DomainRegionCalls.closing(file, region) ?: continue
            if (!opens && closing !== call) continue
            val start = if (opens) name else DomainRegionCalls.opening(file, region)?.calledFunction ?: continue
            val end = closing.calledFunction ?: continue
            return ScopePair(start.textRange, end.textRange)
        }
        return null
    }

    /** The first character after the identifier is usually an opening parenthesis. */
    private fun nameAt(file: PsiFile, offset: Int): LuaIdentifier? {
        if (offset !in 0..file.textLength) return null
        val leaf = file.findElementAt(offset)
        if (leaf is LuaIdentifier) return leaf
        if (offset == 0 || (leaf != null && leaf.textOffset != offset)) return null
        return file.findElementAt(offset - 1) as? LuaIdentifier
    }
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
