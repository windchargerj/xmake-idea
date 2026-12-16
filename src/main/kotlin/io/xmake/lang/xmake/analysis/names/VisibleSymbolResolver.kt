package io.xmake.lang.xmake.analysis.names

import com.intellij.openapi.application.ApplicationManager
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.LuaEnvironment
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.description.project.DescriptionGlobals
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.language.XMakeFile

internal val ApiLookupView.luaEnvironment: LuaEnvironment?
    get() = if (includesEnvironmentBindings) descriptionEnvironment else null

private val descriptionEnvironment = LuaEnvironment(DescriptionGlobals::writesBefore)

internal object VisibleSymbolResolver {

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
        val file = element.containingFile as? XMakeFile
        return element.project.xmakeAnalysis.names.resolve(element.name, context, file, element)
    }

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
        val file = place.containingFile as? XMakeFile
        val lookupPlace = file?.let { lookupPlace(it, place, beforeOffset) } ?: place

        return place.project.xmakeAnalysis.names.resolve(name, context, file, lookupPlace)
    }

    private fun lookupPlace(file: XMakeFile, fallback: PsiElement, beforeOffset: Int): PsiElement {
        if (beforeOffset == fallback.textOffset || file.textLength <= 0) {
            return fallback
        }
        val offset = beforeOffset.coerceIn(0, file.textLength - 1)
        return file.findElementAt(offset) ?: fallback
    }
}

@RequiresReadLock
internal fun LuaIdentifier.importDeclaration(context: ApiLookupView): PsiElement? {
    ApplicationManager.getApplication().assertReadAccessAllowed()
    if (LuaIdentifierRoles.isMemberName(this) || LuaIdentifierRoles.isTableKey(this)) return null
    if (!context.hasScriptScope || name.isBlank()) return null
    if (project.isDisposed || !isValid) return null
    val file = containingFile as? XMakeFile ?: return null
    if (!file.isValid || file.project !== project) return null
    return project.xmakeAnalysis.imports.findReceiverBindingDeclarationElement(file, name, this)
}
