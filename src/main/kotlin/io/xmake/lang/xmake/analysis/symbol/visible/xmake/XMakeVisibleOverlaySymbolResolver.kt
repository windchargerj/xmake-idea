package io.xmake.lang.xmake.analysis.symbol.visible.xmake

import com.intellij.openapi.application.ApplicationManager
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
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
        return find(element.name, context, element)
    }

    fun find(
        name: String,
        context: ApiLookupView,
        lookupPlace: PsiElement
    ): VisibleSymbol? {
        val api = lookupPlace.project.xmakeApi
        val file = lookupPlace.containingFile as? XMakeFile
        return syntheticVisibleSymbol(api, file, lookupPlace, name, context)
            ?: resolveBuiltinSymbol(api, name, context, file, lookupPlace)
    }

    @RequiresReadLock
    fun resolveSyntheticDeclarationElement(
        element: LuaIdentifier,
        context: ApiLookupView
    ): PsiElement? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (LuaIdentifierRoles.isMemberName(element) || LuaIdentifierRoles.isTableKey(element)) return null
        if (!context.hasScriptScope || element.name.isBlank()) return null
        val project = element.project
        if (project.isDisposed || !element.isValid) return null
        val file = element.containingFile as? XMakeFile ?: return null
        if (!file.isValid || file.project !== project) return null
        return project.xmakeApi.findReceiverBindingDeclarationElement(file, element.name, element)
    }

    fun hasSyntheticDeclaration(
        element: LuaIdentifier,
        context: ApiLookupView
    ): Boolean {
        if (LuaIdentifierRoles.isMemberName(element) || LuaIdentifierRoles.isTableKey(element)) {
            return false
        }
        return syntheticVisibleSymbol(
            api = element.project.xmakeApi,
            file = element.containingFile as? XMakeFile,
            place = element,
            name = element.name,
            context = context
        ) != null
    }

    /** Imports and inherited APIs introduce script names without explicit Lua declarations. */
    private fun syntheticVisibleSymbol(
        api: XMakeProjectSemantics,
        file: XMakeFile?,
        place: PsiElement?,
        name: String,
        context: ApiLookupView
    ): VisibleSymbol? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (file == null || name.isBlank() || !context.hasScriptScope) return null

        api.findReceiverBindingFacts(file, name, place)?.let { binding ->
            return VisibleSymbol.ImportedModule(
                name = name,
                modulePath = binding.modulePath,
                inferredType = binding.inferredType,
                bindingLocation = binding.bindingLocation
            )
        }

        return api.findInheritedApi(file, name, place)?.let { VisibleSymbol.InheritedApi(name, it) }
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
