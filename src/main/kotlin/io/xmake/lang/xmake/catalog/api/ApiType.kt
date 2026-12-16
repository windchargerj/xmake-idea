package io.xmake.lang.xmake.catalog.api

import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.toDescriptionEndKeyword
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

sealed interface ApiType {
    val displayText: String

    val modulePath: ModulePath?
        get() = when (this) {
            is DescriptionApi.BuiltinModuleApi -> this.modulePath
            is ScriptApi.BuiltinModuleApi -> this.modulePath
            is ScriptApi.ExtensionModuleApi -> this.modulePath
            is ScriptApi.CallableExtensionModule -> this.modulePath
            else -> null
        }

    val domainType: ConfigurationDomainType?
        get() = when (this) {
            is DescriptionApi.ConfigurationDomainEntry -> this.domainType
            is DescriptionApi.ConfigurationDomainEnd -> this.domainType
            is DescriptionApi.ConfigurationItem -> this.domainType
            else -> null
        }

    val instanceType: InstanceType?
        get() = (this as? ScriptApi.InstanceApi)?.instanceType

    val isModuleApi: Boolean
        get() = modulePath != null

    sealed interface DescriptionApi : ApiType {
        data class ConfigurationDomainEntry(override val domainType: ConfigurationDomainType) : DescriptionApi {
            override val displayText = domainType.toDescriptionKeyword()
        }

        data class ConfigurationDomainEnd(override val domainType: ConfigurationDomainType) : DescriptionApi {
            override val displayText = domainType.toDescriptionEndKeyword()
        }

        data object NamespaceEntry : DescriptionApi {
            override val displayText = DescriptionScopeCallClassifier.NAMESPACE_ENTRY_NAME
        }

        data object NamespaceEnd : DescriptionApi {
            override val displayText = DescriptionScopeCallClassifier.NAMESPACE_END_NAME
        }

        data object GlobalInterface : DescriptionApi {
            override val displayText = "global"
        }

        /** Deprecated `includes` aliases still resolve, but completion omits them. */
        data object DeprecatedRootInterface : DescriptionApi {
            override val displayText = "deprecated"
        }

        data class ConfigurationItem(override val domainType: ConfigurationDomainType) : DescriptionApi {
            override val displayText = domainType.toDescriptionKeyword()
        }

        data class BuiltinModuleApi(override val modulePath: ModulePath) : DescriptionApi {
            override val displayText = modulePath.value
        }
    }

    sealed interface ScriptApi : ApiType {
        data object TopLevelApi : ScriptApi {
            override val displayText = "script"
        }

        data class BuiltinModuleApi(override val modulePath: ModulePath) : ScriptApi {
            override val displayText = modulePath.value
        }

        data class ExtensionModuleApi(override val modulePath: ModulePath) : ScriptApi {
            override val displayText = modulePath.value
        }

        /** The full path names the callable module, as in `target.action.install`. */
        data class CallableExtensionModule(override val modulePath: ModulePath) : ScriptApi {
            override val displayText = modulePath.value
        }

        data class InstanceApi(override val instanceType: InstanceType) : ScriptApi {
            override val displayText = instanceType.value
        }
    }
}
