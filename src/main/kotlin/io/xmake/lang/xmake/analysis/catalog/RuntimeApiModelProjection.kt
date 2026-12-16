package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.modules.path.splitByColon
import io.xmake.lang.xmake.modules.path.splitByDot
import io.xmake.lang.xmake.modules.path.splitByLastDot
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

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

    private fun descriptionModels(catalog: XMakeApiCatalog): List<ApiModel> {
        val apiTypes = catalog.runtimeApiRegistrations
            .filter { it.apiType.isNotEmpty() }
            .associate { it.name.value to it.apiType }

        return buildList {
            addAll(globalInterfaceModels(catalog, apiTypes))
            addAll(scopeApiModels(catalog, apiTypes))
            addAll(builtinModuleApiModels(catalog))
        }
    }

    private fun globalInterfaceModels(
        catalog: XMakeApiCatalog,
        apiTypes: Map<String, String>,
    ): List<ApiModel> = catalog.descriptionBuiltinApis.map { apiName ->
        ApiModel(
            fullName = apiName.value,
            name = apiName.value,
            type = ApiType.DescriptionApi.GlobalInterface,
            availability = ApiAvailability.DESCRIPTION_ONLY,
            registration = DescriptionApiRegistrationProjection.project(apiName, catalog),
            xmakeApiType = apiTypes[apiName.value],
        )
    }

    private fun scopeApiModels(
        catalog: XMakeApiCatalog,
        apiTypes: Map<String, String>,
    ): List<ApiModel> = buildList {
        val seen = mutableSetOf<String>()

        // Explicit exports win. Registrations only fill gaps in the exported scope APIs.
        for (api in catalog.descriptionScopeApis) {
            val fullName = api.value
            val (scope, name) = fullName.splitByDot()
            val domain = scope?.let(ConfigurationDomainType::forScopeKind) ?: continue
            if (seen.add(fullName)) add(scopeApi(fullName, name, domain, apiTypes[fullName]))
        }

        val projectScopes = catalog.environment.projectScopeKinds.toSet()
        for (registration in catalog.runtimeApiRegistrations) {
            val fullName = registration.name.value
            val (scope, name) = fullName.splitByDot()
            if (scope == null || name.isBlank()) continue
            val domain = ConfigurationDomainType.forScopeKind(scope) ?: continue
            if (domain is ConfigurationDomainType.Custom && domain.keyword !in projectScopes) continue
            if (seen.add(fullName)) add(scopeApi(fullName, name, domain, registration.apiType.ifEmpty { null }))
        }
    }

    private fun scopeApi(fullName: String, name: String, domain: ConfigurationDomainType, apiType: String?) =
        ApiModel(
            fullName = fullName,
            name = name,
            type = ApiType.DescriptionApi.ConfigurationItem(domain),
            availability = ApiAvailability.CONFIGURATION_ONLY,
            xmakeApiType = apiType,
        )

    private fun builtinModuleApiModels(catalog: XMakeApiCatalog): List<ApiModel> =
        catalog.descriptionBuiltinModuleApis.filterNot { it.value.isBlank() }.map { apiName ->
            val fullName = apiName.value
            val (modulePath, name) = fullName.splitByDot()
            ApiModel(
                fullName = fullName,
                name = name,
                type = ApiType.DescriptionApi.BuiltinModuleApi(ModulePath(modulePath ?: fullName)),
                availability = ApiAvailability.DESCRIPTION_AND_CONFIGURATION,
            )
        }

    private fun scriptModels(catalog: XMakeApiCatalog): List<ApiModel> = buildList {
        addAll(scriptTopLevelApiModels(catalog))
        addAll(scriptBuiltinModuleApiModels(catalog))
        addAll(scriptExtensionModuleApiModels(catalog))
        addAll(scriptCallableModuleApiModels(catalog))
        addAll(scriptInstanceApiModels(catalog))
    }

    private fun scriptTopLevelApiModels(catalog: XMakeApiCatalog): List<ApiModel> =
        catalog.scriptBuiltinApis.map { apiName ->
            ApiModel(
                fullName = apiName.value,
                name = apiName.value,
                type = ApiType.ScriptApi.TopLevelApi,
                availability = ApiAvailability.SCRIPT_ONLY,
            )
        }

    private fun scriptBuiltinModuleApiModels(catalog: XMakeApiCatalog): List<ApiModel> =
        catalog.scriptBuiltinModuleApis.filterNot { it.value.isBlank() }.map { apiName ->
            val fullName = apiName.value
            val (modulePath, name) = fullName.splitByDot()
            ApiModel(
                fullName = fullName,
                name = name,
                type = ApiType.ScriptApi.BuiltinModuleApi(ModulePath(modulePath ?: fullName)),
                availability = ApiAvailability.SCRIPT_ONLY,
            )
        }

    private fun scriptExtensionModuleApiModels(catalog: XMakeApiCatalog): List<ApiModel> =
        catalog.scriptExtensionModuleApis.filterNot { it.value.isBlank() }.map { apiName ->
            val fullName = apiName.value
            val (modulePath, name) = fullName.splitByLastDot()
            ApiModel(
                fullName = fullName,
                name = name,
                type = ApiType.ScriptApi.ExtensionModuleApi(ModulePath(modulePath ?: fullName)),
                availability = ApiAvailability.SCRIPT_ONLY,
            )
        }

    private fun scriptCallableModuleApiModels(catalog: XMakeApiCatalog): List<ApiModel> =
        catalog.scriptCallableModuleApis.filterNot { it.value.isBlank() }.map { apiName ->
            val modulePath = apiName.value
            ApiModel(
                fullName = modulePath,
                name = modulePath.substringAfterLast('.'),
                type = ApiType.ScriptApi.CallableExtensionModule(ModulePath(modulePath)),
                availability = ApiAvailability.SCRIPT_ONLY,
            )
        }

    private fun scriptInstanceApiModels(catalog: XMakeApiCatalog): List<ApiModel> =
        catalog.scriptInstanceApis.map { apiName ->
            val fullName = apiName.value
            val (instanceType, name) = fullName.splitByColon()
            ApiModel(
                fullName = fullName,
                name = name,
                type = ApiType.ScriptApi.InstanceApi(InstanceType(instanceType ?: fullName)),
                availability = ApiAvailability.SCRIPT_ONLY,
            )
        }
}
