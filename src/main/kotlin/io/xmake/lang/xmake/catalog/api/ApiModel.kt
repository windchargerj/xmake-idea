package io.xmake.lang.xmake.catalog.api

import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

data class ApiModel(
    val fullName: String,
    val name: String,
    val type: ApiType,
    val availability: ApiAvailability,
    val registration: DescriptionApiRegistration = DescriptionApiRegistration.UNKNOWN,
    /** The API type xmake's interpreter registers (`values`, `paths`, `keyvalues`,
     *  `script`, ...); it fixes the argument shape when the docs name no parameters. */
    val xmakeApiType: String? = null,
) {
    val isModuleApi: Boolean
        get() = type.isModuleApi

    val isScriptApi: Boolean
        get() = availability.isScriptAvailable && !availability.isDescriptionAvailable

    val isInstanceApi: Boolean
        get() = type is ApiType.ScriptApi.InstanceApi

    val configurationScopeKind: ConfigurationScopeKind?
        get() = type.configurationScopeKind

    val modulePath: ModulePath?
        get() = type.modulePath

    val instanceType: InstanceType?
        get() = type.instanceType

    val isNamespaceEnd: Boolean
        get() = type is ApiType.DescriptionApi.NamespaceEnd

    val isDeprecatedRootApi: Boolean
        get() = type is ApiType.DescriptionApi.DeprecatedRootInterface

    val displayText: String
        get() = type.displayText
}
