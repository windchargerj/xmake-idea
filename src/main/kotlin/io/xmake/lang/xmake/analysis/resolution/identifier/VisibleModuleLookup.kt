package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.catalog.ProjectApiIndex
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.imports.ImportLookup
import io.xmake.lang.xmake.analysis.imports.lookup.ResolvedImportModuleView
import io.xmake.lang.xmake.analysis.imports.lookup.path.ImportPathLookup
import io.xmake.lang.xmake.analysis.project.ProjectModuleSemantics
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.modules.path.ModulePathUtils

internal class VisibleModuleLookup(
    index: () -> ProjectApiIndex,
    importLookup: () -> ImportLookup
) : ProjectModuleSemantics {

    private val lookup: ProjectApiIndex by lazy(index)

    private val imports: ImportLookup by lazy(importLookup)

    private val importPathLookup: ImportPathLookup by lazy {
        ImportPathLookup { modulePath -> lookup.extensionChildModules(modulePath) }
    }

    private data class VisibleModuleResolution(
        val visiblePath: String,
        val importedModule: ResolvedImportModuleView?
    )

    override fun indexedModuleFunctions(modulePath: String, context: ApiLookupView): List<ApiModel> =
        lookup.moduleFunctions(modulePath, context)

    override fun importChildModules(prefix: String, position: PsiElement?): List<String> =
        importPathLookup.childModules(prefix, position)

    override fun resolveVisibleModulePath(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): String? = resolveVisibleModule(modulePath, context, file, place)?.visiblePath

    override fun visibleModuleFunctions(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): List<ApiModel> {
        val resolution = resolveVisibleModule(modulePath, context, file, place) ?: return emptyList()
        return visibleModuleFunctions(resolution, context)
    }

    override fun visibleModuleFunctionsIncludingImportedModuleApi(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): List<ApiModel> {
        val resolution = resolveVisibleModule(modulePath, context, file, place)
            ?: return findImportedModuleData(modulePath, context, file, place)?.apis.orEmpty()
        return visibleModuleFunctions(resolution, context)
    }

    private fun visibleModuleFunctions(
        resolution: VisibleModuleResolution,
        context: ApiLookupView
    ): List<ApiModel> {
        resolution.importedModule?.let { importedModule ->
            if (importedModule.identifier == resolution.visiblePath) {
                if (!importedModule.isModuleLike) {
                    return emptyList()
                }
                return importedModule.apis
            }
        }
        return lookup.moduleFunctions(resolution.visiblePath, context)
    }

    override fun visibleChildModulesForReceiver(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): List<String> {
        val resolution = resolveVisibleModule(modulePath, context, file, place)
            ?: return findImportedModuleData(modulePath, context, file, place)
                ?.let { lookup.visibleChildModules(modulePath, context) }
                .orEmpty()
        resolution.importedModule?.let { importedModule ->
            if (importedModule.identifier == resolution.visiblePath) {
                return emptyList()
            }
        }
        return lookup.visibleChildModules(resolution.visiblePath, context)
    }

    override fun isVisibleModule(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): Boolean {
        val resolution = resolveVisibleModule(modulePath, context, file, place) ?: return false
        return isVisibleModule(resolution, context)
    }

    override fun isVisibleModulePath(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): Boolean {
        val resolution = resolveVisibleModule(modulePath, context, file, place) ?: return false
        return isVisibleModule(resolution, context) ||
                lookup.visibleChildModules(resolution.visiblePath, context).isNotEmpty()
    }

    private fun isVisibleModule(
        resolution: VisibleModuleResolution,
        context: ApiLookupView
    ): Boolean =
        lookup.isBuiltinModulePath(resolution.visiblePath, context) ||
                (context.isScript && lookup.isExtensionModulePath(resolution.visiblePath)) ||
                (context.isScript &&
                        resolution.importedModule?.identifier == resolution.visiblePath &&
                        resolution.importedModule.isModuleLike)

    private fun resolveVisibleModule(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): VisibleModuleResolution? {
        if (modulePath.isBlank()) {
            return null
        }

        if (lookup.isBuiltinModulePath(modulePath, context)) {
            return VisibleModuleResolution(
                visiblePath = modulePath,
                importedModule = null
            )
        }

        if (!context.isScript || file == null) {
            return null
        }

        val importView = imports.viewAt(file, place)
        val pathSegments = ModulePathUtils.parse(modulePath)
        val firstSegment = pathSegments.firstOrNull() ?: return null
        val importedModule = importView.resolveReceiverModule(firstSegment) ?: return null
        if (!importedModule.isModuleLike) {
            return null
        }

        val visiblePath = (listOf(importedModule.identifier) + pathSegments.drop(1)).joinToString(".")
        return VisibleModuleResolution(
            visiblePath = visiblePath,
            importedModule = importedModule
        )
    }

    private fun findImportedModuleData(
        modulePath: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): ResolvedImportModuleView? {
        if (modulePath.isBlank() || !context.isScript || file == null) {
            return null
        }
        return imports.viewAt(file, place).importedModules
            .asReversed()
            .firstOrNull { importedModule ->
                importedModule.identifier == modulePath &&
                        importedModule.isModuleLike &&
                        (importedModule.receiverBindingNames.isNotEmpty() || importedModule.hasReturnCaptureBinding)
            }
    }
}
