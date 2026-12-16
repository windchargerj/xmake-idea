package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.analysis.lookup.DomainRegion
import io.xmake.lang.xmake.analysis.lookup.DomainRoot

import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.toDescriptionEndKeywordOrNull

/** The calls that open and close a scope, read back from the file at the offsets the region model
 *  keeps. The model stores offsets alone; whatever points at a scope's calls goes through here. */
internal object DomainRegionCalls {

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
        return call.takeIf { it.textRange.endOffset == end && it.calleeName == keyword }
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
