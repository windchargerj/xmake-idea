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

    /** xmake registers one type per API; the interpreter keys scope APIs as `scope.api`. */
    private fun descriptionModels(catalog: XMakeApiCatalog): List<ApiModel> {
        val apiTypes = catalog.runtimeApiRegistrations
            .mapNotNull { registration -> registration.apiType.takeIf(String::isNotEmpty)?.let { registration.name.value to it } }
            .toMap()
        val projectScopeKinds = catalog.environment.projectScopeKinds.toSet()
        return buildList {
            addAll(globalInterfaceModels(catalog, apiTypes))
            addAll(scopeApiModels(catalog, apiTypes, projectScopeKinds))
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

    /** The scope APIs: the ones the export family names first, then the ones the runtime
     *  registers beyond it, one model per full name. */
    private fun scopeApiModels(
        catalog: XMakeApiCatalog,
        apiTypes: Map<String, String>,
        projectScopeKinds: Set<String>,
    ): List<ApiModel> {
        val projected = mutableSetOf<String>()
        return buildList {
            addAll(exportedScopeApiModels(catalog, apiTypes, projected))
            addAll(registeredScopeApiModels(catalog, projectScopeKinds, projected))
        }
    }

    private fun exportedScopeApiModels(
        catalog: XMakeApiCatalog,
        apiTypes: Map<String, String>,
        projected: MutableSet<String>,
    ): List<ApiModel> = catalog.descriptionScopeApis.mapNotNull { apiName ->
        val fullName = apiName.value
        val (scopeName, name) = fullName.splitByDot()
        val domainType = scopeName?.let(ConfigurationDomainType::forScopeKind) ?: return@mapNotNull null
        if (!projected.add(fullName)) return@mapNotNull null
        ApiModel(
            fullName = fullName,
            name = name,
            type = ApiType.DescriptionApi.ConfigurationItem(domainType),
            availability = ApiAvailability.CONFIGURATION_ONLY,
            xmakeApiType = apiTypes[fullName],
        )
    }

    private fun registeredScopeApiModels(
        catalog: XMakeApiCatalog,
        projectScopeKinds: Set<String>,
        projected: MutableSet<String>,
    ): List<ApiModel> = catalog.runtimeApiRegistrations.mapNotNull { registration ->
        val fullName = registration.name.value
        val (scopeName, name) = fullName.splitByDot()
        if (scopeName == null || name.isBlank()) return@mapNotNull null
        val domainType = ConfigurationDomainType.forScopeKind(scopeName) ?: return@mapNotNull null
        if (domainType is ConfigurationDomainType.Custom && domainType.keyword !in projectScopeKinds) return@mapNotNull null
        if (!projected.add(fullName)) return@mapNotNull null
        ApiModel(
            fullName = fullName,
            name = name,
            type = ApiType.DescriptionApi.ConfigurationItem(domainType),
            availability = ApiAvailability.CONFIGURATION_ONLY,
            xmakeApiType = registration.apiType.ifEmpty { null },
        )
    }

    private fun builtinModuleApiModels(catalog: XMakeApiCatalog): List<ApiModel> =
        catalog.descriptionBuiltinModuleApis.mapNotNull { apiName ->
            val fullName = apiName.value
            if (fullName.isBlank()) return@mapNotNull null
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
        catalog.scriptBuiltinModuleApis.mapNotNull { apiName ->
            val fullName = apiName.value
            if (fullName.isBlank()) return@mapNotNull null
            val (modulePath, name) = fullName.splitByDot()
            ApiModel(
                fullName = fullName,
                name = name,
                type = ApiType.ScriptApi.BuiltinModuleApi(ModulePath(modulePath ?: fullName)),
                availability = ApiAvailability.SCRIPT_ONLY,
            )
        }

    private fun scriptExtensionModuleApiModels(catalog: XMakeApiCatalog): List<ApiModel> =
        catalog.scriptExtensionModuleApis.mapNotNull { apiName ->
            val fullName = apiName.value
            if (fullName.isBlank()) return@mapNotNull null
            val (modulePath, name) = fullName.splitByLastDot()
            ApiModel(
                fullName = fullName,
                name = name,
                type = ApiType.ScriptApi.ExtensionModuleApi(ModulePath(modulePath ?: fullName)),
                availability = ApiAvailability.SCRIPT_ONLY,
            )
        }

    private fun scriptCallableModuleApiModels(catalog: XMakeApiCatalog): List<ApiModel> =
        catalog.scriptCallableModuleApis.mapNotNull { apiName ->
            val modulePath = apiName.value
            if (modulePath.isBlank()) return@mapNotNull null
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
