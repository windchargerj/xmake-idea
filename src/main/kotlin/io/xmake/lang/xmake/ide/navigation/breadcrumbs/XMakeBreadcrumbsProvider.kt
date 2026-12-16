package io.xmake.lang.xmake.ide.navigation.breadcrumbs

import com.intellij.icons.AllIcons
import com.intellij.lang.Language
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.TokenType
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.parents
import com.intellij.ui.breadcrumbs.BreadcrumbsProvider
import io.xmake.lang.lua.analysis.calls.isDirectGlobalCall
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaFunctionDefinition
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.analysis.context.DomainRegionCalls
import io.xmake.lang.xmake.analysis.context.DomainRegionSelection
import io.xmake.lang.xmake.analysis.lookup.DomainRoot
import io.xmake.lang.xmake.analysis.context.xmakeScopes
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.XMakeLanguage
import javax.swing.Icon

class XMakeBreadcrumbsProvider : BreadcrumbsProvider {

    override fun getLanguages(): Array<Language> = arrayOf(XMakeLanguage.INSTANCE)

    override fun acceptElement(element: PsiElement): Boolean = crumbOf(element) != null

    override fun getElementInfo(element: PsiElement): String = crumbOf(element)?.text ?: element.text

    override fun getElementIcon(element: PsiElement): Icon? = crumbOf(element)?.icon

    override fun getElementTooltip(element: PsiElement): String? = crumbOf(element)?.tooltip

    override fun acceptStickyElement(element: PsiElement): Boolean =
        element !is XMakeFile && acceptElement(element)

    override fun getParent(element: PsiElement): PsiElement? {
        val file = element.containingFile ?: return null
        if (element === file) return null
        // A scope opener and its contents are PSI siblings. Whichever starts later,
        // the enclosing function or the scope, is the nearer parent.
        val function = element.parents(withSelf = false)
            .takeWhile { it !== file }
            .firstOrNull { crumbOf(it) != null }
        val scope = enclosingScopeOpening(file, element)
        return listOfNotNull(function, scope)
            .filter { it !== element }
            .maxByOrNull { it.textRange.startOffset }
            ?: file
    }

    private class Crumb(val text: String, val icon: Icon?, val tooltip: String?)

    private fun crumbOf(element: PsiElement): Crumb? = when {
        element is XMakeFile -> Crumb(element.name, element.getIcon(0), null)
        element is LuaFunctionCall -> callCrumb(element)
        else -> functionStatementCrumb(element)
    }

    private fun callCrumb(call: LuaFunctionCall): Crumb? {
        val name = call.calleeName ?: return null
        if (!call.isDirectGlobalCall()) return null
        val scopeKinds = call.project.xmakeApi.projectScopeKinds
        val kind = when (val structural = DescriptionScopeCallClassifier.classify(name, scopeKinds)) {
            is DescriptionScopeCall.ConfigurationEntry -> structural.type.toDescriptionKeyword()
            DescriptionScopeCall.NamespaceEntry -> DescriptionScopeCallClassifier.NAMESPACE_ENTRY_NAME
            else -> null
        }
        if (kind != null) return scopeCrumb(name, DomainRegionCalls.declaredName(call), kind)
        if (!LuaCallArgumentShapes.hasFunctionBodyArgument(call)) return null
        return Crumb(name, AllIcons.Nodes.Function, name)
    }

    private fun scopeCrumb(keyword: String, name: String?, kind: String): Crumb =
        Crumb(
            text = if (name == null) keyword else "$keyword $name",
            icon = null,
            tooltip = if (name == null) "Xmake $kind" else "Xmake $kind: $name",
        )

    /** `local function helper()` and `function mod.tool()`: the statement that owns the body
     *  by a direct child. A function written as an expression is no statement of its own. */
    private fun functionStatementCrumb(element: PsiElement): Crumb? {
        val body = element.children.filterIsInstance<LuaFunctionBody>().singleOrNull() ?: return null
        if (element is LuaFunctionDefinition) return null
        val name = generateSequence(body.prevSibling) { it.prevSibling }
            .firstOrNull { it.node.elementType != TokenType.WHITE_SPACE }
            ?.text
            ?.takeIf { it.isNotBlank() }
            ?: return null
        return Crumb(name, AllIcons.Nodes.Function, "function $name")
    }

    private fun enclosingScopeOpening(file: PsiFile, element: PsiElement): LuaFunctionCall? {
        val regions = file.xmakeScopes().regions
        return DomainRegionSelection.regionsAt(regions, element.textRange.startOffset, file.textLength)
            .asSequence()
            .filter { region ->
                region.domain == DomainKind.CONFIGURATION ||
                    (region.domain == DomainKind.DESCRIPTION && region.root is DomainRoot.Namespace)
            }
            .mapNotNull { region -> DomainRegionCalls.opening(file, region) }
            // Skip the element's own opening call to avoid a cycle.
            .firstOrNull { call -> !PsiTreeUtil.isAncestor(call, element, false) }
    }
}
