package io.xmake.lang.xmake.ide.navigation.structure

import com.intellij.icons.AllIcons
import com.intellij.navigation.ItemPresentation
import com.intellij.psi.PsiElement
import io.xmake.icons.XMakeIcons
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.shape.LuaCallArgumentShapes
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import java.util.Locale
import javax.swing.Icon

class XMakeDomainRegionItemPresentation(private val element: PsiElement): ItemPresentation {
    override fun getPresentableText(): String {
        val calleeName = (element as? LuaFunctionCall)?.calleeName
        val scopeKinds = element.project.xmakeApi.projectScopeKinds
        return when (val structuralCall = calleeName?.let { DescriptionScopeCallClassifier.classify(it, scopeKinds) }) {
            DescriptionScopeCall.NamespaceEntry -> "Namespace"
            is DescriptionScopeCall.ConfigurationEntry -> structuralCall.type.displayName()
            else -> element.text
        }
    }

    override fun getLocationString(): String {
        return (element as? LuaFunctionCall)?.let(LuaCallArgumentShapes::firstArgumentDisplayText).orEmpty()
    }

    override fun getIcon(unused: Boolean): Icon {
        val calleeName = (element as? LuaFunctionCall)?.calleeName ?: return XMakeIcons.TARGET
        return when (val structuralCall = DescriptionScopeCallClassifier.classify(
            calleeName,
            element.project.xmakeApi.projectScopeKinds,
        )) {
            DescriptionScopeCall.NamespaceEntry -> AllIcons.Nodes.Folder
            is DescriptionScopeCall.ConfigurationEntry -> iconFor(structuralCall.type)
            else -> XMakeIcons.TARGET
        }
    }

}

private fun iconFor(type: ConfigurationDomainType): Icon =
    when (type) {
        ConfigurationDomainType.TARGET -> XMakeIcons.TARGET
        ConfigurationDomainType.OPTION -> AllIcons.Nodes.Property
        ConfigurationDomainType.PACKAGE -> AllIcons.Nodes.Package
        ConfigurationDomainType.RULE -> AllIcons.Nodes.Function
        ConfigurationDomainType.TOOLCHAIN -> AllIcons.General.Settings
        ConfigurationDomainType.TASK -> AllIcons.Nodes.Tag
        is ConfigurationDomainType.Custom -> AllIcons.Nodes.Tag
        ConfigurationDomainType.UNKNOWN -> AllIcons.Nodes.Folder
    }

private fun ConfigurationDomainType.displayName(): String =
    toDescriptionKeyword().replaceFirstChar { first ->
        if (first.isLowerCase()) first.titlecase(Locale.ROOT) else first.toString()
    }
