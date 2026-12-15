package io.xmake.lang.xmake.analysis.symbol.visible.resolution

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.context.PsiApiLookupContext
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.symbol.visible.lua.LuaVisibleSymbolResolution
import io.xmake.lang.xmake.analysis.symbol.visible.lua.LuaVisibleSymbolResolver
import io.xmake.lang.xmake.analysis.symbol.visible.xmake.XMakeVisibleOverlaySymbolResolver
import io.xmake.lang.xmake.language.XMakeFile

internal object VisibleSymbolResolver {

    fun resolve(
        element: LuaIdentifier,
        context: ApiLookupView = PsiApiLookupContext.forIdentifier(element)
    ): VisibleSymbol? {
        when (val luaSymbol = LuaVisibleSymbolResolver.resolve(element)) {
            is LuaVisibleSymbolResolution.Resolved -> return luaSymbol.symbol
            LuaVisibleSymbolResolution.Consumed -> return null
            LuaVisibleSymbolResolution.NotApplicable -> Unit
        }
        return XMakeVisibleOverlaySymbolResolver.resolve(element, context)
    }

    fun find(
        place: PsiElement,
        name: String,
        beforeOffset: Int = place.textOffset,
        context: ApiLookupView
    ): VisibleSymbol? {
        LuaVisibleSymbolResolver.find(place, name, beforeOffset)?.let { return it }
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
