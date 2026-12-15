package io.xmake.lang.xmake.analysis.symbol.visible.xmake

import com.intellij.openapi.application.ApplicationManager
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.description.project.DescriptionFiles
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePath

internal object XMakeVisibleOverlaySymbolResolver {

    fun resolve(
        element: LuaIdentifier,
        context: ApiLookupView
    ): VisibleSymbol? {
        if (LuaIdentifierRoles.isMemberName(element) || LuaIdentifierRoles.isTableKey(element)) return null
        val api = element.project.xmakeApi
        val file = element.containingFile as? XMakeFile
        syntheticVisibleSymbol(api, file, element, element.name, context)?.let { return it }

        descriptionGlobalDeclaration(element, context)?.let { return VisibleSymbol.Local(it, inferredType = null) }

        return resolveBuiltinSymbol(
            projectSemantics = api,
            name = element.name,
            context = context,
            file = file,
            place = element
        )
    }

    fun find(
        name: String,
        context: ApiLookupView,
        lookupPlace: PsiElement
    ): VisibleSymbol? {
        val api = lookupPlace.project.xmakeApi
        val file = lookupPlace.containingFile as? XMakeFile
        syntheticVisibleSymbol(api, file, lookupPlace, name, context)?.let { return it }

        return resolveBuiltinSymbol(
            projectSemantics = api,
            name = name,
            context = context,
            file = file,
            place = lookupPlace
        )
    }

    @RequiresReadLock
    fun resolveSyntheticDeclarationElement(
        element: LuaIdentifier,
        context: ApiLookupView
    ): PsiElement? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (LuaIdentifierRoles.isMemberName(element) || LuaIdentifierRoles.isTableKey(element)) return null
        if (!context.isScript || element.name.isBlank()) return null
        val project = element.project
        if (project.isDisposed || !element.isValid) return null
        val file = element.containingFile as? XMakeFile ?: return null
        if (!file.isValid || file.project !== project) return null
        return project.xmakeApi.findReceiverBindingDeclarationElement(file, element.name, element)
    }

    fun hasSyntheticDeclaration(
        element: LuaIdentifier,
        context: ApiLookupView
    ): Boolean =
        !LuaIdentifierRoles.isMemberName(element) &&
            !LuaIdentifierRoles.isTableKey(element) &&
            syntheticVisibleSymbol(
            api = element.project.xmakeApi,
            file = element.containingFile as? XMakeFile,
            place = element,
            name = element.name,
            context = context
        ) != null

    /** Whether a description file xmake loads before [element] gives [element]'s name a global.
     *  Every description file shares one environment; a script has another one and sees none of
     *  them (`core/base/interpreter.lua`, `setfenv(script, self._PUBLIC)`). */
    fun hasDescriptionGlobal(element: LuaIdentifier, context: ApiLookupView): Boolean {
        if (!context.isDescription && !context.isConfiguration) return false
        return DescriptionFiles.loadedGlobalBefore(element, element.name) != null
    }

    /** Where a global [element]'s name is given, in a file the IDE reads as xmake; null where
     *  [hasDescriptionGlobal] is false, and for a file the IDE holds as no xmake file. */
    fun descriptionGlobalDeclaration(element: LuaIdentifier, context: ApiLookupView): LuaIdentifier? {
        if (!context.isDescription && !context.isConfiguration) return null
        return DescriptionFiles.globalDeclarationBefore(element, element.name) as? LuaIdentifier
    }

    /** What xmake binds [name] to without any written declaration: an import-created module
     *  binding, or an inherited module API. Scripts only; description files see none of them. */
    private fun syntheticVisibleSymbol(
        api: XMakeProjectSemantics,
        file: XMakeFile?,
        place: PsiElement?,
        name: String,
        context: ApiLookupView
    ): VisibleSymbol? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (file == null || name.isBlank() || !context.isScript) return null

        api.findReceiverBindingFacts(file, name, place)?.let { binding ->
            return VisibleSymbol.ImportedModule(
                name = name,
                modulePath = binding.modulePath,
                inferredType = binding.inferredType,
                bindingLocation = binding.bindingLocation
            )
        }

        api.findInheritedApi(file, name, place)?.let { return VisibleSymbol.InheritedApi(name, it) }
        return null
    }

    private fun resolveBuiltinSymbol(
        projectSemantics: XMakeProjectSemantics,
        name: String,
        context: ApiLookupView,
        file: XMakeFile?,
        place: PsiElement?
    ): VisibleSymbol? {
        projectSemantics.resolveVisibleModulePath(name, context, file, place)
            ?.takeIf { projectSemantics.isBuiltinModulePath(it, context) || projectSemantics.isExtensionModulePath(it) }
            ?.let { modulePath ->
                val modulePathValue = ModulePath(modulePath)
                return VisibleSymbol.BuiltinModule(
                    modulePath = modulePathValue,
                    inferredType = XMakeType.Module(modulePathValue)
                )
            }

        return projectSemantics.findUnqualifiedApi(name, context, file, place)?.let(VisibleSymbol::BuiltinApi)
    }
}
