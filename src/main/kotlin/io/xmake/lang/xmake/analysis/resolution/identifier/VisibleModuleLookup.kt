package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.imports.ImportLookup
import io.xmake.lang.xmake.analysis.imports.lookup.ModuleInScope
import io.xmake.lang.xmake.analysis.imports.lookup.path.ImportPathLookup
import io.xmake.lang.xmake.analysis.project.ModuleMembers
import io.xmake.lang.xmake.analysis.project.ProjectModules
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePathUtils

internal class VisibleModuleLookup(
    private val catalog: ProjectApiCatalog,
    private val imports: ImportLookup,
) : ProjectModules {
    private val importPathLookup = ImportPathLookup(catalog::extensionChildModules)

    private data class VisibleModule(
        val path: String,
        val exactImport: ModuleInScope? = null,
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

    override fun receiverFunctions(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): List<ApiModel> {
        if (file == null) return catalog.moduleFunctions(modulePath, context)
        val resolution = resolveVisibleModule(modulePath, context, file, place)
            ?: return findImportByPath(modulePath, context, file, place)?.apis.orEmpty()
        return visibleFunctions(resolution, context)
    }

    private fun visibleFunctions(
        resolution: VisibleModule,
        context: ApiLookupView
    ): List<ApiModel> {
        return resolution.exactImport?.apis ?: catalog.moduleFunctions(resolution.path, context)
    }

    override fun completionMembers(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?,
        hasUnknownMembers: Boolean,
    ): ModuleMembers {
        val visible = resolveVisibleModule(modulePath, context, file, place)
        if (visible != null) {
            val functions = visibleFunctions(visible, context)
            val children = if (visible.exactImport == null) {
                catalog.visibleChildModules(visible.path, context)
            } else {
                emptyList()
            }
            // Even an empty visible module shadows an extension with the same name.
            if (functions.isNotEmpty() || children.isNotEmpty() || isVisible(visible, context)) {
                return ModuleMembers(functions, children)
            }
        } else {
            val imported = findImportByPath(modulePath, context, file, place)
            if (imported != null) {
                val functions = if (hasUnknownMembers) imported.apis else emptyList()
                val children = catalog.visibleChildModules(modulePath, context)
                if (functions.isNotEmpty() || children.isNotEmpty()) return ModuleMembers(functions, children)
            }
        }

        // An inferred alias may already carry the extension's canonical path.
        val script = if (context.hasScriptScope) context else place?.let(LookupContext::at)
        if (script == null || !script.hasScriptScope || !catalog.isExtensionModulePath(modulePath)) {
            return ModuleMembers(emptyList(), emptyList())
        }
        return ModuleMembers(catalog.moduleFunctions(modulePath, script), catalog.extensionChildModules(modulePath))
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
        if (catalog.isBuiltinModulePath(modulePath, context)) return VisibleModule(modulePath)
        if (!context.hasScriptScope || file == null) return null

        val importView = imports.viewAt(file, place)
        val pathSegments = ModulePathUtils.parse(modulePath)
        val firstSegment = pathSegments.firstOrNull() ?: return null
        val importedModule = importView.resolveReceiverModule(firstSegment) ?: return null
        if (!importedModule.isModuleLike) return null

        val path = importedModule.modulePathText
        if (pathSegments.size == 1) return VisibleModule(path, importedModule)
        // Submodules have their own catalog entries, independent of the imported root's exports.
        return VisibleModule((listOf(path) + pathSegments.drop(1)).joinToString("."))
    }

    private fun findImportByPath(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): ModuleInScope? {
        if (modulePath.isBlank() || !context.hasScriptScope || file == null) {
            return null
        }
        return imports.viewAt(file, place).importedModules
            .asReversed()
            .firstOrNull { importedModule ->
                importedModule.modulePathText == modulePath &&
                        importedModule.isModuleLike &&
                        (importedModule.namesInScope.isNotEmpty() || importedModule.hasReturnCapture)
            }
    }
}
