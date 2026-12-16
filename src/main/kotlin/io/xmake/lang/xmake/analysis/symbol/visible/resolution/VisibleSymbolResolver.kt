package io.xmake.lang.xmake.analysis.symbol.visible.resolution

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.symbol.visible.lua.LuaVisibleSymbolResolution
import io.xmake.lang.xmake.analysis.symbol.visible.lua.LuaVisibleSymbolResolver
import io.xmake.lang.xmake.analysis.symbol.visible.xmake.XMakeVisibleOverlaySymbolResolver
import io.xmake.lang.xmake.language.XMakeFile

internal object VisibleSymbolResolver {

    fun resolve(
        element: LuaIdentifier,
        context: ApiLookupView = LookupContext.forIdentifier(element)
    ): VisibleSymbol? {
        val lua = LuaVisibleSymbolResolver.resolve(element, includeEnvironment = context.includesEnvironmentBindings)
        return when (lua) {
            is LuaVisibleSymbolResolution.Resolved -> lua.symbol
            LuaVisibleSymbolResolution.Consumed -> null
            LuaVisibleSymbolResolution.NotApplicable -> XMakeVisibleOverlaySymbolResolver.resolve(element, context)
        }
    }

    fun find(
        place: PsiElement,
        name: String,
        beforeOffset: Int = place.textOffset,
        context: ApiLookupView
    ): VisibleSymbol? {
        LuaVisibleSymbolResolver.find(
            place,
            name,
            beforeOffset,
            includeEnvironment = context.includesEnvironmentBindings,
        )?.let { return it }
        val file = place.containingFile as? XMakeFile
        val lookupPlace = file?.let { lookupPlace(it, place, beforeOffset) } ?: place

        return XMakeVisibleOverlaySymbolResolver.find(name, context, lookupPlace)
    }

    private fun lookupPlace(file: XMakeFile, fallback: PsiElement, beforeOffset: Int): PsiElement {
        if (beforeOffset == fallback.textOffset || file.textLength <= 0) {
            return fallback
        }
        val offset = beforeOffset.coerceIn(0, file.textLength - 1)
        return file.findElementAt(offset) ?: fallback
    }
}
