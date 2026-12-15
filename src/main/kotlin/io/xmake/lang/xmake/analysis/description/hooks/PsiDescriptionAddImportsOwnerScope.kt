package io.xmake.lang.xmake.analysis.description.hooks

import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword

/**
 * The description scope whose `add_imports` a call reads: target, option, rule or package;
 * the root of the description reads target's. A null result does not establish that an Xmake
 * scope is illegal, unsupported, or absent.
 */
internal object PsiDescriptionAddImportsOwnerScope {
    private val supportedDomains = setOf(
        ConfigurationDomainType.TARGET,
        ConfigurationDomainType.OPTION,
        ConfigurationDomainType.RULE,
        ConfigurationDomainType.PACKAGE
    )

    fun resolve(
        call: LuaFunctionCall,
        apiExists: (String) -> Boolean
    ): ConfigurationDomainType? {
        val domainState = PsiDomainContextQuery.stateAt(call)
        val domainType = domainState.configurationType
        if (domainType == null) {
            if (domainState.domain != DomainKind.DESCRIPTION) {
                return null
            }
            // The root has the kind `target` (`core/project/project.lua`, `project.interpreter`).
            return ConfigurationDomainType.TARGET.takeIf {
                apiExists("target.add_imports")
            }
        }
        if (domainType !in supportedDomains) {
            return null
        }
        val apiFullName = "${domainType.toDescriptionKeyword()}.add_imports"
        return domainType.takeIf { apiExists(apiFullName) }
    }
}
