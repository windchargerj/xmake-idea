package io.xmake.lang.xmake.analysis.symbol.visible.lua

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.analysis.LuaNameVisibilityResolver
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol

internal sealed interface LuaVisibleSymbolResolution {
    data class Resolved(val symbol: VisibleSymbol.Local) : LuaVisibleSymbolResolution
    object Consumed : LuaVisibleSymbolResolution
    object NotApplicable : LuaVisibleSymbolResolution
}

internal object LuaVisibleSymbolResolver {

    fun resolve(element: LuaIdentifier): LuaVisibleSymbolResolution {
        if (LuaIdentifierRoles.isGotoLabelReference(element)) {
            val declaration = LuaLabelVisibility.resolveLabelReference(element)
                ?: return LuaVisibleSymbolResolution.Consumed
            return LuaVisibleSymbolResolution.Resolved(VisibleSymbol.Local(declaration, inferredType = null))
        }
        if (LuaIdentifierRoles.isLabel(element)) {
            return LuaVisibleSymbolResolution.Resolved(VisibleSymbol.Local(element, inferredType = null))
        }

        return (LuaNameVisibilityResolver.resolveLocal(element) as? LuaIdentifier)
            ?.let { declaration ->
                LuaVisibleSymbolResolution.Resolved(VisibleSymbol.Local(declaration, inferredType = null))
            }
            ?: LuaVisibleSymbolResolution.NotApplicable
    }

    fun find(
        place: PsiElement,
        name: String,
        beforeOffset: Int
    ): VisibleSymbol.Local? =
        LuaNameVisibilityResolver.findVisibleDeclaration(place, name, beforeOffset)
            ?.let { declaration -> VisibleSymbol.Local(declaration, inferredType = null) }
}
