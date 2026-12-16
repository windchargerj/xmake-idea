package io.xmake.lang.xmake.ide.navigation.structure

import com.intellij.ide.structureView.StructureViewTreeElement
import com.intellij.ide.util.treeView.smartTree.SortableTreeElement
import com.intellij.ide.util.treeView.smartTree.TreeElement
import com.intellij.navigation.ItemPresentation
import com.intellij.navigation.NavigationItem
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.scopes.DomainRegionCalls
import io.xmake.lang.xmake.analysis.scopes.xmakeScopes
import io.xmake.lang.xmake.analysis.scopes.model.DomainRegion
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.ide.declaredNamespace
import io.xmake.lang.xmake.ide.isScopeEntryByName
import io.xmake.lang.xmake.ide.scopeCallByName
import io.xmake.lang.xmake.ide.scopeParentRoot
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
        return if (element is LuaFunctionCall && element.isScopeEntryByName()) {
            XMakeDomainRegionItemPresentation(element)
        } else {
            XMakeStructureItemPresentation(element)
        }
    }

    override fun getChildren(): Array<out TreeElement?> {
        val file = element.containingFile as? XMakeFile ?: return emptyArray()
        // Keep recovered regions with a live opener. Only a namespace can own other entries.
        val parent = when {
            element is XMakeFile -> null
            region?.declaredNamespace != null && element is LuaFunctionCall &&
                element.scopeCallByName() == DescriptionScopeCall.NamespaceEntry -> region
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
        if (scopeParentRoot != parentRoot) return false
        if (parentRegion == null) return true
        val parentStart = parentRegion.rangeStartOffset ?: return true
        val parentEnd = parentRegion.rangeEndOffset ?: return true
        val start = rangeStartOffset ?: return false
        val end = rangeEndOffset ?: return false
        return start > parentStart && end <= parentEnd
    }
}
