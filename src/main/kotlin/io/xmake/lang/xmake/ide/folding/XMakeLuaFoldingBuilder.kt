package io.xmake.lang.xmake.ide.folding

import com.intellij.lang.ASTNode
import com.intellij.lang.folding.CustomFoldingBuilder
import com.intellij.lang.folding.FoldingDescriptor
import com.intellij.openapi.editor.Document
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.context.DomainRegion
import io.xmake.lang.xmake.analysis.context.DomainRegionCalls
import io.xmake.lang.xmake.analysis.context.DomainRoot
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull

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
        PsiDomainContextQuery.regions(file).forEach { region ->
            when (region.domain) {
                DomainKind.CONFIGURATION -> addConfigurationDescriptor(descriptors, file, region)
                DomainKind.SCRIPT -> addScriptDescriptor(descriptors, file, region)
                DomainKind.DESCRIPTION -> addNamespaceDescriptor(descriptors, file, region)
                DomainKind.UNKNOWN -> Unit
            }
        }
    }

    private fun addConfigurationDescriptor(
        descriptors: MutableList<FoldingDescriptor>,
        root: PsiElement,
        region: DomainRegion
    ) {
        val range = region.toTextRange() ?: return
        if (range.length <= 0) {
            return
        }
        val call = DomainRegionCalls.opening(root.containingFile, region) ?: return
        val anchor = findAnchor(root, range) ?: return
        val keyword = region.configurationType?.toDescriptionKeywordOrNull() ?: return
        val firstString = PsiTreeUtil.findChildOfType(call, LuaString::class.java)?.text ?: ""
        val placeholder = "$keyword($firstString)"
        descriptors.add(FoldingDescriptor(anchor.node, range, null, placeholder))
    }

    private fun addNamespaceDescriptor(
        descriptors: MutableList<FoldingDescriptor>,
        root: PsiElement,
        region: DomainRegion
    ) {
        val range = region.toTextRange() ?: return
        if (range.length <= 0 || region.root !is DomainRoot.Namespace) {
            return
        }
        val call = DomainRegionCalls.opening(root.containingFile, region) ?: return
        val anchor = findAnchor(root, range) ?: return
        val firstString = PsiTreeUtil.findChildOfType(call, LuaString::class.java)?.text ?: ""
        descriptors.add(FoldingDescriptor(anchor.node, range, null, "namespace($firstString)"))
    }

    private fun addScriptDescriptor(
        descriptors: MutableList<FoldingDescriptor>,
        root: PsiElement,
        region: DomainRegion
    ) {
        val range = region.toTextRange() ?: return
        if (range.length <= SCRIPT_SCOPE_FOLD_THRESHOLD) {
            return
        }
        val anchor = findAnchor(root, range) ?: return
        descriptors.add(FoldingDescriptor(anchor.node, range))
    }

    override fun getLanguagePlaceholderText(node: ASTNode, range: TextRange): String = "..."

    override fun isRegionCollapsedByDefault(node: ASTNode): Boolean = false

    private fun DomainRegion.toTextRange(): TextRange? {
        val start = rangeStartOffset ?: return null
        val end = rangeEndOffset ?: return null
        return TextRange(start, end)
    }

    private fun findAnchor(root: PsiElement, range: TextRange): PsiElement? {
        val file = root.containingFile
        val start = file.findElementAt(range.startOffset) ?: return file
        val endOffset = (range.endOffset - 1).coerceAtLeast(range.startOffset)
        val end = file.findElementAt(endOffset) ?: return start
        return PsiTreeUtil.findCommonParent(start, end) ?: file
    }
}
