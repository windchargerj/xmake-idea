package io.xmake.lang.lua.analysis

import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.IdentifierDeclarationKind
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles

internal object VisibleDeclarationQuery {
    fun visibleDeclarations(
        place: PsiElement,
        beforeOffset: Int = place.textOffset
    ): List<VisibleDeclarationSemantics> =
        LuaNameVisibilityResolver.visibleDeclarations(place, beforeOffset)
            .map(::semantics)

    private fun semantics(element: LuaIdentifier): VisibleDeclarationSemantics =
        VisibleDeclarationSemantics(
            name = element.name,
            kind = LuaIdentifierRoles.declarationKind(element)?.takeIf { it != IdentifierDeclarationKind.LABEL }
                ?: IdentifierDeclarationKind.LOCAL_VARIABLE
        )
}
