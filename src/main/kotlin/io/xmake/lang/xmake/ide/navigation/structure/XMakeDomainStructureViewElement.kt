package io.xmake.lang.xmake.ide.navigation.structure

import com.intellij.ide.structureView.StructureViewTreeElement
import com.intellij.ide.util.treeView.smartTree.SortableTreeElement
import com.intellij.ide.util.treeView.smartTree.TreeElement
import com.intellij.navigation.ItemPresentation
import com.intellij.navigation.NavigationItem
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.lookup.DomainRegion
import io.xmake.lang.xmake.analysis.context.DomainRegionCalls
import io.xmake.lang.xmake.analysis.lookup.DomainRoot
import io.xmake.lang.xmake.analysis.context.xmakeScopes
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.language.XMakeFile

open class XMakeDomainStructureViewElement(
    @JvmField protected val element: PsiElement,
    private val region: DomainRegion? = null
) : StructureViewTreeElement, SortableTreeElement {

    override fun getValue(): Any = element

    override fun navigate(requestFocus: Boolean) {
        (element as? NavigationItem)?.navigate(requestFocus)
    }

    override fun canNavigate(): Boolean = element is NavigationItem && element.canNavigate()

    override fun canNavigateToSource(): Boolean = element is NavigationItem && element.canNavigateToSource()

    override fun getAlphaSortKey(): String {
        val item = presentation
        return listOfNotNull(item.presentableText, item.locationString).joinToString(" ").ifBlank { element.text }
    }

    override fun getPresentation(): ItemPresentation {
        val name = (element as? LuaFunctionCall)?.calleeName ?: return XMakeStructureItemPresentation(element)
        return if (DescriptionScopeCallClassifier.isStructuralEntry(name, element.project.xmakeApi.projectScopeKinds)) {
            XMakeDomainRegionItemPresentation(element)
        } else {
            XMakeStructureItemPresentation(element)
        }
    }

    override fun getChildren(): Array<out TreeElement?> {
        val file = element.containingFile as? XMakeFile ?: return emptyArray()
        // A configuration shares its namespace root with its siblings but never owns them.
        val parent = when {
            element is XMakeFile -> null
            region != null && isNamespaceNode(element, region) -> region
            else -> return emptyArray()
        }

        return file.xmakeScopes().regions
            .asSequence()
            .filter { it.isDirectChildOf(parent) }
            .mapNotNull { childRegion ->
                DomainRegionCalls.opening(file, childRegion)?.let { XMakeDomainStructureViewElement(it, childRegion) }
            }
            .distinctBy { it.element.textRange }
            .toList()
            .toTypedArray()
    }

    private fun DomainRegion.isDirectChildOf(parentRegion: DomainRegion?): Boolean {
        val parentRoot = parentRegion?.root ?: DomainRoot.Global
        val matches = when (domain) {
            DomainKind.CONFIGURATION -> root == parentRoot
            DomainKind.DESCRIPTION -> root is DomainRoot.Namespace && root.parent == parentRoot
            DomainKind.SCRIPT, DomainKind.UNKNOWN -> false
        }
        if (!matches) return false
        if (parentRegion == null) return true
        val parentStart = parentRegion.rangeStartOffset ?: return true
        val parentEnd = parentRegion.rangeEndOffset ?: return true
        val start = rangeStartOffset ?: return false
        val end = rangeEndOffset ?: return false
        return start > parentStart && end <= parentEnd
    }

    private fun isNamespaceNode(element: PsiElement, region: DomainRegion): Boolean {
        if (element !is LuaFunctionCall || region.domain != DomainKind.DESCRIPTION) return false
        if (region.root !is DomainRoot.Namespace) return false
        val calleeName = element.calleeName ?: return false
        return DescriptionScopeCallClassifier.classify(
            calleeName,
            element.project.xmakeApi.projectScopeKinds,
        ) is DescriptionScopeCall.NamespaceEntry
    }
}
