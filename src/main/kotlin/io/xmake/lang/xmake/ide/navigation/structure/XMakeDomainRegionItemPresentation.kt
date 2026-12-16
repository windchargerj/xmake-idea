package io.xmake.lang.xmake.ide.navigation.structure

import com.intellij.icons.AllIcons
import com.intellij.navigation.ItemPresentation
import com.intellij.psi.PsiElement
import io.xmake.icons.XMakeIcons
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import io.xmake.lang.xmake.ide.scopeCallByName
import java.util.Locale
import javax.swing.Icon

class XMakeDomainRegionItemPresentation(private val element: PsiElement) : ItemPresentation {
    // The catalog or the PSI can change while the tree keeps this presentation.
    private val call: LuaFunctionCall? get() = element as? LuaFunctionCall

    override fun getPresentableText(): String =
        when (val entry = call?.scopeCallByName()) {
            DescriptionScopeCall.NamespaceEntry -> "Namespace"
            is DescriptionScopeCall.ConfigurationEntry -> entry.scopeKind.displayName()
            else -> element.text
        }

    override fun getLocationString(): String =
        call?.let(LuaCallArgumentShapes::firstArgumentDisplayText).orEmpty()

    override fun getIcon(unused: Boolean): Icon =
        when (val entry = call?.scopeCallByName()) {
            DescriptionScopeCall.NamespaceEntry -> AllIcons.Nodes.Folder
            is DescriptionScopeCall.ConfigurationEntry -> iconFor(entry.scopeKind)
            else -> XMakeIcons.TARGET
        }
}

private fun iconFor(scopeKind: ConfigurationScopeKind): Icon =
    when (scopeKind) {
        ConfigurationScopeKind.TARGET -> XMakeIcons.TARGET
        ConfigurationScopeKind.OPTION -> AllIcons.Nodes.Property
        ConfigurationScopeKind.PACKAGE -> AllIcons.Nodes.Package
        ConfigurationScopeKind.RULE -> AllIcons.Nodes.Function
        ConfigurationScopeKind.TOOLCHAIN -> AllIcons.General.Settings
        ConfigurationScopeKind.TASK -> AllIcons.Nodes.Tag
        is ConfigurationScopeKind.Custom -> AllIcons.Nodes.Tag
        ConfigurationScopeKind.UNKNOWN -> AllIcons.Nodes.Folder
    }

private fun ConfigurationScopeKind.displayName(): String =
    toDescriptionKeyword().replaceFirstChar { first ->
        if (first.isLowerCase()) first.titlecase(Locale.ROOT) else first.toString()
    }
