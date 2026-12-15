package io.xmake.lang.lua.analysis

import io.xmake.lang.lua.psi.IdentifierDeclarationKind

data class VisibleDeclarationSemantics(
    val name: String,
    val kind: IdentifierDeclarationKind
) {

    init {
        require(name.isNotBlank()) { "name must not be blank" }
    }
}
