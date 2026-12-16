package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.imports.ImportLookup
import io.xmake.lang.xmake.analysis.imports.lookup.path.ImportPathLookup
import io.xmake.lang.xmake.analysis.lookup.InferredValue
import io.xmake.lang.xmake.analysis.project.ModuleMembers
import io.xmake.lang.xmake.analysis.project.ProjectModules
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.resolution.memberReceiver
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePath

internal class VisibleModuleLookup(
    private val catalog: ProjectApiCatalog,
    private val imports: ImportLookup,
) : ProjectModules {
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

    override fun isVisible(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): Boolean {
        val resolution = resolveReceiver(modulePath, context, file, place) ?: return false
        return isVisible(resolution, context)
    }

    override fun isVisiblePath(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): Boolean {
        val resolution = resolveReceiver(modulePath, context, file, place) ?: return false
        return isVisible(resolution, context) ||
                catalog.visibleChildModules(resolution.path.value, context).isNotEmpty()
    }

    private fun isVisible(
        resolution: MemberReceiver.Module,
        context: ApiLookupView
    ): Boolean {
        if (catalog.isBuiltinModulePath(resolution.path.value, context)) return true
        if (!context.hasScriptScope) return false
        return catalog.isExtensionModulePath(resolution.path.value) || resolution.exactBinding != null
    }

    override fun resolveReceiver(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?,
    ): MemberReceiver.Module? {
        if (modulePath.isBlank()) return null
        if (context.hasScriptScope && file != null) {
            val binding = imports.findReceiverModule(file, modulePath.substringBefore('.'), place)
            if (binding != null) {
                return InferredValue(binding).memberReceiver(modulePath, MemberAccess.DOT) as? MemberReceiver.Module
            }
        }
        if (!catalog.isBuiltinModulePath(modulePath, context)) return null
        val path = ModulePath(modulePath)
        return MemberReceiver.Module(path, InferredValue(XMakeType.Module(path)))
    }
}
