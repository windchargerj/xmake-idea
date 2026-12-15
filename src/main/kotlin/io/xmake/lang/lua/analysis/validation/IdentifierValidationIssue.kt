package io.xmake.lang.lua.analysis.validation

import io.xmake.lang.lua.psi.LuaIdentifier

/**
 * Identifier validation issue data class.
 */
internal data class IdentifierValidationIssue(
    val message: String,
    val availableScopes: List<String>,
    val severity: IdentifierValidationSeverity = IdentifierValidationSeverity.ERROR,
    val errorElement: LuaIdentifier? = null
)

internal enum class IdentifierValidationSeverity {
    ERROR,
    WARNING
}
