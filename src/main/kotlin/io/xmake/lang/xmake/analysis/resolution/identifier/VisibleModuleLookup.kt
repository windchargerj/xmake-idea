package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.imports.ImportLookup
import io.xmake.lang.xmake.analysis.imports.lookup.path.ImportPathLookup
import io.xmake.lang.xmake.analysis.lookup.ImportedModuleBinding
import io.xmake.lang.xmake.analysis.lookup.pathForReceiver
import io.xmake.lang.xmake.analysis.project.ModuleMembers
import io.xmake.lang.xmake.analysis.project.ProjectModules
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.isModuleLike

internal class VisibleModuleLookup(
    private val catalog: ProjectApiCatalog,
    private val imports: ImportLookup,
) : ProjectModules {
    private val importPathLookup = ImportPathLookup(catalog::extensionChildModules)

    private data class VisibleModule(
        val path: String,
        val exactImport: ImportedModuleBinding? = null,
    )

    override fun importChildren(prefix: String, position: PsiElement?): List<String> =
        importPathLookup.childModules(prefix, position)

    override fun resolvePath(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): String? = resolveVisibleModule(modulePath, context, file, place)?.path

    override fun visibleFunctions(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): List<ApiModel> {
        val resolution = resolveVisibleModule(modulePath, context, file, place) ?: return emptyList()
        return visibleFunctions(resolution, context)
    }

    private fun visibleFunctions(
        resolution: VisibleModule,
        context: ApiLookupView
    ): List<ApiModel> {
        val binding = resolution.exactImport
        if (binding != null && !binding.isCatalogNamespace) return binding.apis
        return catalog.moduleFunctions(resolution.path, context)
    }

    override fun completionMembers(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?,
        binding: ImportedModuleBinding?,
    ): ModuleMembers {
        val visible = if (binding == null) {
            resolveVisibleModule(modulePath, context, file, place)
        } else {
            boundModule(binding, modulePath)
        } ?: return ModuleMembers(emptyList(), emptyList())
        val children = if (visible.exactImport?.isLocal == true) {
            emptyList()
        } else {
            catalog.visibleChildModules(visible.path, context)
        }
        return ModuleMembers(visibleFunctions(visible, context), children)
    }

    override fun isVisible(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): Boolean {
        val resolution = resolveVisibleModule(modulePath, context, file, place) ?: return false
        return isVisible(resolution, context)
    }

    override fun isVisiblePath(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): Boolean {
        val resolution = resolveVisibleModule(modulePath, context, file, place) ?: return false
        return isVisible(resolution, context) ||
                catalog.visibleChildModules(resolution.path, context).isNotEmpty()
    }

    private fun isVisible(
        resolution: VisibleModule,
        context: ApiLookupView
    ): Boolean {
        if (catalog.isBuiltinModulePath(resolution.path, context)) return true
        if (!context.hasScriptScope) return false
        return catalog.isExtensionModulePath(resolution.path) || resolution.exactImport != null
    }

    private fun resolveVisibleModule(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): VisibleModule? {
        if (modulePath.isBlank()) return null
        if (context.hasScriptScope && file != null) {
            val receiver = modulePath.substringBefore('.')
            val binding = imports.findReceiverModule(file, receiver, place)
            if (binding != null) {
                val path = binding.pathForReceiver(modulePath) ?: return null
                return VisibleModule(path.value, binding.takeIf { path == it.modulePath })
            }
        }
        return if (catalog.isBuiltinModulePath(modulePath, context)) VisibleModule(modulePath) else null
    }

    private fun boundModule(binding: ImportedModuleBinding, path: String): VisibleModule? {
        if (!binding.kind.isModuleLike) return null
        if (path == binding.modulePath.value) return VisibleModule(path, binding)
        // Only catalog namespaces can supply child modules of an imported root.
        if (binding.isLocal || !path.startsWith("${binding.modulePath}.")) return null
        return VisibleModule(path)
    }
}
