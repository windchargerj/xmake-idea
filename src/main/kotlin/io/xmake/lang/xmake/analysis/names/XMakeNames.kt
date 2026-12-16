package io.xmake.lang.xmake.analysis.names

import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.description.ownership.isScopeVisible
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.project.ProjectImports
import io.xmake.lang.xmake.analysis.project.ProjectModules
import io.xmake.lang.xmake.analysis.project.ProjectNames
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePath

/** A member requires a receiver unless an import explicitly exposes it. */
internal val ApiModel.isUnqualifiedApi: Boolean
    get() = !isModuleApi && !isInstanceApi

internal class XMakeNames(
    private val catalog: ProjectApiCatalog,
    private val imports: ProjectImports,
    private val modules: ProjectModules,
) : ProjectNames {
    override fun resolve(
        name: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): VisibleSymbol? {
        if (name.isBlank()) return null
        if (context.hasScriptScope && file != null) {
            imports.findReceiverBindingFacts(file, name, place)?.let { binding ->
                return VisibleSymbol.ImportedModule(name, binding.modulePath, binding.inferredType)
            }
            imports.findInheritedApi(file, name, place)?.let { return VisibleSymbol.InheritedApi(name, it) }
        }

        val path = modules.resolvePath(name, context, file, place)
        if (path != null && (catalog.isBuiltinModulePath(path, context) || catalog.isExtensionModulePath(path))) {
            return VisibleSymbol.BuiltinModule(ModulePath(path))
        }

        val anchor = file ?: place
        return catalog.findByName(name).firstOrNull { api ->
            api.isUnqualifiedApi && ApiContextualAvailability.isAvailable(api, context) &&
                (anchor == null || api.isScopeVisible { projectScopeKinds(anchor) })
        }?.let(VisibleSymbol::BuiltinApi)
    }
}
