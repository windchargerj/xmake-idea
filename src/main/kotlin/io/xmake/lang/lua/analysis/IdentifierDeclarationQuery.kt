package io.xmake.lang.lua.analysis

import io.xmake.lang.lua.psi.IdentifierDeclarationKind
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles

internal object IdentifierDeclarationQuery {
    fun semantics(element: LuaIdentifier): IdentifierDeclarationSemantics =
        IdentifierDeclarationSemantics(
            kind = LuaIdentifierRoles.declarationKind(element)
                ?: if (LuaIdentifierRoles.isFunctionDeclarationName(element)) {
                    IdentifierDeclarationKind.FUNCTION
                } else {
                    IdentifierDeclarationKind.UNKNOWN
                }
        )
}
