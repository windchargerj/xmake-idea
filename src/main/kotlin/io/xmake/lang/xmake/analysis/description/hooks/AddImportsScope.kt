package io.xmake.lang.xmake.analysis.description.hooks


import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.context.domainState
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword

/**
 * The description scope whose `add_imports` a call reads: target, option, rule or package;
 * the root of the description reads target's. A null result does not establish that an Xmake
 * scope is illegal, unsupported, or absent.
 */
internal object AddImportsScope {
    private val supportedScopeKinds = setOf(
        ConfigurationScopeKind.TARGET,
        ConfigurationScopeKind.OPTION,
        ConfigurationScopeKind.RULE,
        ConfigurationScopeKind.PACKAGE
    )

    fun resolve(
        call: LuaFunctionCall,
        apiExists: (String) -> Boolean
    ): ConfigurationScopeKind? {
        val scopeKind = call.domainState().lookupView.commonDescriptionApiScopeKind ?: return null
        if (scopeKind !in supportedScopeKinds) {
            return null
        }
        val apiFullName = "${scopeKind.toDescriptionKeyword()}.add_imports"
        return scopeKind.takeIf { apiExists(apiFullName) }
    }
}
