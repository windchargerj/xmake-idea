package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.imports.lookup.path.ImportPathLookup
import io.xmake.lang.xmake.analysis.project.ModuleMembers
import io.xmake.lang.xmake.analysis.project.ProjectModules
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView

internal class VisibleModuleLookup(private val catalog: ProjectApiCatalog) : ProjectModules {
    private val importPathLookup = ImportPathLookup(catalog::extensionChildModules)

    override fun importChildren(prefix: String, position: PsiElement?): List<String> =
        importPathLookup.childModules(prefix, position)

    override fun completionMembers(receiver: MemberReceiver.Module, context: ApiLookupView): ModuleMembers {
        val binding = receiver.exactBinding
        val path = receiver.path.value
        val functions = if (binding != null && !binding.isCatalogNamespace) {
            binding.apis
        } else {
            catalog.moduleFunctions(path, context)
        }
        val children = if (binding?.isLocal == true) emptyList() else catalog.visibleChildModules(path, context)
        return ModuleMembers(functions, children)
    }
}
