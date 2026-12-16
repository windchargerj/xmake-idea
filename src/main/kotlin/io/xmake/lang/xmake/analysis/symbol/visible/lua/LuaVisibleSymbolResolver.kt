package io.xmake.lang.xmake.analysis.symbol.visible.lua

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.analysis.LuaEnvironment
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol

internal sealed interface LuaVisibleSymbolResolution {
    data class Resolved(val symbol: VisibleSymbol.LuaBinding) : LuaVisibleSymbolResolution
    object Consumed : LuaVisibleSymbolResolution
    object NotApplicable : LuaVisibleSymbolResolution
}

internal object LuaVisibleSymbolResolver {

    fun resolve(
        element: LuaIdentifier,
        environment: LuaEnvironment?
    ): LuaVisibleSymbolResolution {
        val declaration = when {
            LuaIdentifierRoles.isGotoLabelReference(element) ->
                LuaLabelVisibility.resolveLabelReference(element) ?: return LuaVisibleSymbolResolution.Consumed
            LuaIdentifierRoles.isLabel(element) -> element
            else -> LuaNameVisibility.resolveBinding(element, environment)
                ?: return LuaVisibleSymbolResolution.NotApplicable
        }
        return LuaVisibleSymbolResolution.Resolved(VisibleSymbol.LuaBinding(declaration, inferredType = null))
    }

    fun find(
        place: PsiElement,
        name: String,
        beforeOffset: Int,
        environment: LuaEnvironment?
    ): VisibleSymbol.LuaBinding? =
        LuaNameVisibility.findBinding(place, name, beforeOffset, environment)
            ?.let { declaration -> VisibleSymbol.LuaBinding(declaration, inferredType = null) }
}
