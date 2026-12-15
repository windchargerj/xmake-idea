package io.xmake.lang.xmake.ide.navigation.structure

import com.intellij.ide.structureView.StructureViewTreeElement
import com.intellij.ide.util.treeView.smartTree.SortableTreeElement
import com.intellij.ide.util.treeView.smartTree.TreeElement
import com.intellij.navigation.ItemPresentation
import com.intellij.navigation.NavigationItem
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.context.DomainRegion
import io.xmake.lang.xmake.analysis.context.DomainRegionCalls
import io.xmake.lang.xmake.analysis.context.DomainRoot
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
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

    override fun getAlphaSortKey(): String =
        listOfNotNull(
            presentation.presentableText,
            presentation.locationString
        ).joinToString(" ").ifBlank { element.text }

    override fun getPresentation(): ItemPresentation =
        when (element) {
            is LuaFunctionCall if isStructuralOpeningCall(element) ->
                XMakeDomainRegionItemPresentation(element)

            else -> XMakeStructureItemPresentation(element)
        }

    override fun getChildren(): Array<out TreeElement?> {
        val file = element.containingFile as? XMakeFile ?: return emptyArray()
        val parentRoot = when {
            element is XMakeFile -> DomainRoot.Global
            region?.root is DomainRoot.Namespace -> region.root
            else -> return emptyArray()
        }

        return PsiDomainContextQuery.regions(file)
            .asSequence()
            .filter { it.isDirectChildOf(parentRoot) }
            .mapNotNull { childRegion ->
                DomainRegionCalls.opening(file, childRegion)?.let { XMakeDomainStructureViewElement(it, childRegion) }
            }
            .distinctBy { (it.value as? PsiElement)?.textRange }
            .toList()
            .toTypedArray()
    }

    private fun DomainRegion.isDirectChildOf(parentRoot: DomainRoot): Boolean =
        when (domain) {
            DomainKind.CONFIGURATION -> root == parentRoot
            DomainKind.DESCRIPTION -> root is DomainRoot.Namespace && root.parent == parentRoot
            DomainKind.SCRIPT, DomainKind.UNKNOWN -> false
        }

    private fun isStructuralOpeningCall(call: LuaFunctionCall): Boolean {
        val calleeName = call.calleeName ?: return false
        return when (DescriptionScopeCallClassifier.classify(calleeName, call.project.xmakeApi.projectScopeKinds)) {
            DescriptionScopeCall.NamespaceEntry,
            is DescriptionScopeCall.ConfigurationEntry -> true
            else -> false
        }
    }
}
