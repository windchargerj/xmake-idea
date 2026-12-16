package io.xmake.lang.xmake.ide.folding

import com.intellij.lang.ASTNode
import com.intellij.lang.folding.CustomFoldingBuilder
import com.intellij.lang.folding.FoldingDescriptor
import com.intellij.openapi.editor.Document
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.scopes.DomainRegionCalls
import io.xmake.lang.xmake.analysis.scopes.xmakeScopes
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import io.xmake.lang.xmake.ide.declaredNamespace

class XMakeLuaFoldingBuilder : CustomFoldingBuilder(), DumbAware {

    companion object {
        private const val SCRIPT_SCOPE_FOLD_THRESHOLD = 5000
    }

    override fun buildLanguageFoldRegions(
        descriptors: MutableList<FoldingDescriptor>,
        element: PsiElement,
        document: Document,
        quick: Boolean
    ) {
        val file = element.containingFile ?: return
        file.xmakeScopes().regions.mapNotNullTo(descriptors) { it.foldDescriptor(file) }
    }

    // A recovered scope needs a nonempty range and an opener, but no explicit end call.
    private fun DomainRegion.foldDescriptor(file: PsiFile): FoldingDescriptor? {
        val range = toTextRange() ?: return null
        if (range.length <= 0) return null
        if (domain == DomainKind.SCRIPT) {
            if (range.length <= SCRIPT_SCOPE_FOLD_THRESHOLD) return null
            return FoldingDescriptor(findAnchor(file, range).node, range)
        }

        val keyword = when {
            domain == DomainKind.CONFIGURATION -> configurationScopeKind?.toDescriptionKeywordOrNull() ?: return null
            declaredNamespace != null -> DescriptionScopeCallClassifier.NAMESPACE_ENTRY_NAME
            else -> return null
        }
        val call = DomainRegionCalls.opening(file, this) ?: return null
        // Preserve the first string's source spelling, including quotes.
        val firstString = PsiTreeUtil.findChildOfType(call, LuaString::class.java)?.text.orEmpty()
        return FoldingDescriptor(findAnchor(file, range).node, range, null, "$keyword($firstString)")
    }

    override fun getLanguagePlaceholderText(node: ASTNode, range: TextRange): String = "..."

    override fun isRegionCollapsedByDefault(node: ASTNode): Boolean = false

    private fun DomainRegion.toTextRange(): TextRange? {
        val start = rangeStartOffset ?: return null
        val end = rangeEndOffset ?: return null
        return TextRange(start, end)
    }

    private fun findAnchor(file: PsiFile, range: TextRange): PsiElement {
        val start = file.findElementAt(range.startOffset) ?: return file
        val endOffset = (range.endOffset - 1).coerceAtLeast(range.startOffset)
        val end = file.findElementAt(endOffset) ?: return start
        return PsiTreeUtil.findCommonParent(start, end) ?: file
    }
}
