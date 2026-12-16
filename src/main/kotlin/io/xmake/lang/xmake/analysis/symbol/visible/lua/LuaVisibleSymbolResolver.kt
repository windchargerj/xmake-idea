package io.xmake.lang.xmake.analysis.symbol.visible.lua

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol

internal sealed interface LuaVisibleSymbolResolution {
    data class Resolved(val symbol: VisibleSymbol.Local) : LuaVisibleSymbolResolution
    object Consumed : LuaVisibleSymbolResolution
    object NotApplicable : LuaVisibleSymbolResolution
}

internal object LuaVisibleSymbolResolver {

    fun resolve(
        element: LuaIdentifier,
        includeEnvironment: Boolean = true
    ): LuaVisibleSymbolResolution {
        val declaration = when {
            LuaIdentifierRoles.isGotoLabelReference(element) ->
                LuaLabelVisibility.resolveLabelReference(element) ?: return LuaVisibleSymbolResolution.Consumed
            LuaIdentifierRoles.isLabel(element) -> element
            else -> LuaNameVisibility.resolveBinding(element, includeEnvironment)
                ?: return LuaVisibleSymbolResolution.NotApplicable
        }
        return LuaVisibleSymbolResolution.Resolved(VisibleSymbol.Local(declaration, inferredType = null))
    }

    fun find(
        place: PsiElement,
        name: String,
        beforeOffset: Int,
        includeEnvironment: Boolean = true
    ): VisibleSymbol.Local? =
        LuaNameVisibility.findBinding(place, name, beforeOffset, includeEnvironment)
            ?.let { declaration -> VisibleSymbol.Local(declaration, inferredType = null) }
}
