package io.xmake.lang.xmake.analysis.names

import com.intellij.openapi.application.ApplicationManager
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.LuaEnvironment
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.description.ownership.isScopeVisible
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.description.project.DescriptionGlobals
import io.xmake.lang.xmake.analysis.imports.importsAt
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePath

/** A member requires a receiver unless an import explicitly exposes it. */
internal val ApiModel.isUnqualifiedApi: Boolean
    get() = !isModuleApi && !isInstanceApi

internal val ApiLookupView.luaEnvironment: LuaEnvironment?
    get() = if (includesEnvironmentBindings) descriptionEnvironment else null

private val descriptionEnvironment = LuaEnvironment(DescriptionGlobals::writesBefore)

internal object VisibleSymbolResolver {

    @RequiresReadLock
    fun resolve(
        element: LuaIdentifier,
        context: ApiLookupView = LookupContext.forIdentifier(element)
    ): VisibleSymbol? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (LuaIdentifierRoles.isGotoLabelReference(element)) {
            val label = LuaLabelVisibility.resolveLabelReference(element) ?: return null
            return VisibleSymbol.LuaBinding(label)
        }
        if (LuaIdentifierRoles.isLabel(element)) return VisibleSymbol.LuaBinding(element)
        LuaNameVisibility.resolveBinding(element, context.luaEnvironment)?.let {
            return VisibleSymbol.LuaBinding(it)
        }
        if (LuaIdentifierRoles.isMemberName(element) || LuaIdentifierRoles.isTableKey(element)) return null
        return resolveXMakeName(element, element.name, context)
    }

    @RequiresReadLock
    fun find(
        place: PsiElement,
        name: String,
        beforeOffset: Int = place.textOffset,
        context: ApiLookupView
    ): VisibleSymbol? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        LuaNameVisibility.findBinding(place, name, beforeOffset, context.luaEnvironment)?.let { declaration ->
            return VisibleSymbol.LuaBinding(declaration)
        }
        return resolveXMakeName(place, name, context, beforeOffset)
    }

    private fun resolveXMakeName(
        place: PsiElement,
        name: String,
        context: ApiLookupView,
        beforeOffset: Int? = null,
    ): VisibleSymbol? {
        if (name.isBlank()) return null
        val file = place.containingFile as? XMakeFile
        if (context.hasScriptScope && file != null) {
            val useSite = if (beforeOffset == null || beforeOffset == place.textOffset || file.textLength == 0) {
                place
            } else {
                file.findElementAt(beforeOffset.coerceIn(0, file.textLength - 1)) ?: place
            }
            val imports = file.importsAt(useSite)
            imports.resolveReceiver(name)?.let { return it }
            imports.resolveInheritedApi(name)?.let { return VisibleSymbol.InheritedApi(name, it) }
        }

        val catalog = place.project.xmakeAnalysis.catalog
        if (catalog.isBuiltinModulePath(name, context)) return VisibleSymbol.BuiltinModule(ModulePath(name))
        return catalog.findByName(name).firstOrNull { api ->
            api.isUnqualifiedApi && ApiContextualAvailability.isAvailable(api, context) &&
                api.isScopeVisible { projectScopeKinds(file ?: place) }
        }?.let(VisibleSymbol::BuiltinApi)
    }
}
