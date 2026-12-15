package io.xmake.lang.lua.analysis

import io.xmake.lang.lua.psi.IdentifierDeclarationKind

data class IdentifierDeclarationSemantics(
    val kind: IdentifierDeclarationKind
) {
    val isDeclarationOwner: Boolean
        get() = kind != IdentifierDeclarationKind.UNKNOWN
}
