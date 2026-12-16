package io.xmake.lang.xmake.catalog.api

import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

/** A Lua declaration can also be the navigation target of an API reported by Xmake. */
enum class ApiOrigin { XMAKE, LUA_SOURCE }

data class ApiModel(
    val fullName: String,
    val name: String,
    val type: ApiType,
    val availability: ApiAvailability,
    val registration: DescriptionApiRegistration = DescriptionApiRegistration.UNKNOWN,
    /** The API type xmake's interpreter registers (`values`, `paths`, `keyvalues`,
     *  `script`, ...); it fixes the argument shape when the docs name no parameters. */
    val xmakeApiType: String? = null,
    val origin: ApiOrigin = ApiOrigin.XMAKE,
) {
    companion object {
        fun luaModuleExport(path: ModulePath, name: String): ApiModel = ApiModel(
            fullName = "$path.$name",
            name = name,
            type = ApiType.ScriptApi.ExtensionModuleApi(path),
            availability = ApiAvailability.SCRIPT_ONLY,
            origin = ApiOrigin.LUA_SOURCE,
        )
    }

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
