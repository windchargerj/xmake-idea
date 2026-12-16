package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeApiName
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath
import io.xmake.lang.xmake.script.modules.splitByColon
import io.xmake.lang.xmake.script.modules.splitByDot
import io.xmake.lang.xmake.script.modules.splitByLastDot

internal data class RuntimeApiModelGroups(
    val description: List<ApiModel>,
    val script: List<ApiModel>,
)

/** Maps only canonical runtime-export families; local and compensating entries are separate. */
internal object RuntimeApiModelProjection {

    fun project(catalog: XMakeApiCatalog): RuntimeApiModelGroups = RuntimeApiModelGroups(
        description = descriptionModels(catalog),
        script = scriptModels(catalog),
    )

    private fun descriptionModels(catalog: XMakeApiCatalog): List<ApiModel> = buildList {
        val registrations = DescriptionApiRegistrationProjection(catalog)
        catalog.descriptionBuiltinApis.mapTo(this) { api ->
            ApiModel(
                fullName = api.value,
                name = api.value,
                type = ApiType.DescriptionApi.GlobalInterface,
                availability = ApiAvailability.DESCRIPTION_ONLY,
                registration = registrations.registrationFor(api),
                xmakeApiType = registrations.exportedType(api),
            )
        }
        addScopeApis(catalog, registrations)
        addBuiltinModuleApis(catalog.descriptionBuiltinModuleApis, ApiAvailability.DESCRIPTION_AND_CONFIGURATION) {
            ApiType.DescriptionApi.BuiltinModuleApi(it)
        }
    }

    private fun MutableList<ApiModel>.addScopeApis(
        catalog: XMakeApiCatalog,
        registrations: DescriptionApiRegistrationProjection,
    ) {
        val seen = mutableSetOf<XMakeApiName>()
        for (api in catalog.descriptionScopeApis) {
            val model = api.scopeApi(registrations.exportedType(api)) ?: continue
            if (seen.add(api)) add(model)
        }

        // Only the first registration may fill a gap, and only for a known project or builtin scope.
        val scopeKinds = ConfigurationScopeKind.forScopeKinds(catalog.environment.projectScopeKinds).toSet()
        for ((api, _, apiType) in registrations.records) {
            if (api in seen) continue
            val model = api.scopeApi(apiType.ifEmpty { null }) ?: continue
            if (model.name.isBlank() || model.configurationScopeKind !in scopeKinds) continue
            seen.add(api)
            add(model)
        }
    }

    private fun XMakeApiName.scopeApi(apiType: String?): ApiModel? {
        val (scope, name) = value.splitByDot()
        val scopeKind = scope?.let(ConfigurationScopeKind::forScopeKind) ?: return null
        return ApiModel(
            fullName = value,
            name = name,
            type = ApiType.DescriptionApi.ConfigurationItem(scopeKind),
            availability = ApiAvailability.CONFIGURATION_ONLY,
            xmakeApiType = apiType,
        )
    }

    private fun scriptModels(catalog: XMakeApiCatalog): List<ApiModel> = buildList {
        catalog.scriptBuiltinApis.mapTo(this) { api ->
            ApiModel(api.value, api.value, ApiType.ScriptApi.TopLevelApi, ApiAvailability.SCRIPT_ONLY)
        }
        addBuiltinModuleApis(catalog.scriptBuiltinModuleApis, ApiAvailability.SCRIPT_ONLY) {
            ApiType.ScriptApi.BuiltinModuleApi(it)
        }
        for (api in catalog.scriptExtensionModuleApis) {
            val fullName = api.value
            if (fullName.isBlank()) continue
            val (modulePath, name) = fullName.splitByLastDot()
            val type = ApiType.ScriptApi.ExtensionModuleApi(ModulePath(modulePath ?: fullName))
            add(ApiModel(fullName, name, type, ApiAvailability.SCRIPT_ONLY))
        }
        for (api in catalog.scriptCallableModuleApis) {
            val modulePath = api.value
            if (modulePath.isBlank()) continue
            val type = ApiType.ScriptApi.CallableExtensionModule(ModulePath(modulePath))
            add(ApiModel(modulePath, modulePath.substringAfterLast('.'), type, ApiAvailability.SCRIPT_ONLY))
        }
        for (api in catalog.scriptInstanceApis) {
            val fullName = api.value
            val (instanceType, name) = fullName.splitByColon()
            val type = ApiType.ScriptApi.InstanceApi(InstanceType(instanceType ?: fullName))
            add(ApiModel(fullName, name, type, ApiAvailability.SCRIPT_ONLY))
        }
    }

    private inline fun MutableList<ApiModel>.addBuiltinModuleApis(
        apis: List<XMakeApiName>,
        availability: ApiAvailability,
        type: (ModulePath) -> ApiType,
    ) {
        for (api in apis) {
            val fullName = api.value
            if (fullName.isBlank()) continue
            val (modulePath, name) = fullName.splitByDot()
            add(ApiModel(fullName, name, type(ModulePath(modulePath ?: fullName)), availability))
        }
    }
}
