package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.toDescriptionEndKeyword
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword

/** Combines independently known project-local entries with the current runtime snapshot. */
internal object ProjectApiModelComposition {
    fun compose(snapshot: CatalogSnapshot<XMakeApiCatalog>): ProjectApiCatalogState {
        val catalog = (snapshot as? CatalogSnapshot.Ready)?.value
        val runtime = catalog
            ?.let(RuntimeApiModelProjection::project)
            ?: RuntimeApiModelGroups(emptyList(), emptyList())
        val scopeKinds = ConfigurationScopeKind.forScopeKinds(
            catalog?.environment?.projectScopeKinds.orEmpty(),
        )

        val models = buildList {
            addAll(structuralModels(scopeKinds))
            addAll(runtime.description)
            addAll(deprecatedRootAliases(catalog))
            addAll(fallbackTaskModels(runtime.description, catalog))
            addAll(runtime.script)
        }
        return ProjectApiCatalogState.create(snapshot, models)
    }

    private fun structuralModels(scopeKinds: List<ConfigurationScopeKind>): List<ApiModel> = buildList {
        fun addKeyword(name: String, type: ApiType, availability: ApiAvailability = ApiAvailability.DESCRIPTION_ONLY) {
            add(ApiModel(fullName = name, name = name, type = type, availability = availability))
        }

        for (scopeKind in scopeKinds) {
            addKeyword(scopeKind.toDescriptionKeyword(), ApiType.DescriptionApi.ConfigurationDomainEntry(scopeKind))
        }
        addKeyword(DescriptionScopeCallClassifier.NAMESPACE_ENTRY_NAME, ApiType.DescriptionApi.NamespaceEntry)

        for (scopeKind in scopeKinds) {
            addKeyword(
                scopeKind.toDescriptionEndKeyword(),
                ApiType.DescriptionApi.ConfigurationDomainEnd(scopeKind),
                ApiAvailability.CONFIGURATION_ONLY
            )
        }
        addKeyword(DescriptionScopeCallClassifier.NAMESPACE_END_NAME, ApiType.DescriptionApi.NamespaceEnd)
    }

    private fun fallbackTaskModels(
        runtimeDescriptionModels: List<ApiModel>,
        catalog: XMakeApiCatalog?,
    ): List<ApiModel> {
        // A successful registration dump is authoritative, even if a newer xmake dropped a task API.
        if (catalog?.sourcesOk?.get("runtime_api_registrations") == true) return emptyList()
        val projectedFullNames = runtimeDescriptionModels.mapTo(mutableSetOf()) { it.fullName }
        return SOURCE_VERIFIED_TASK_ITEMS
            .filterNot { "task.$it" in projectedFullNames }
            .map { name ->
                ApiModel(
                    fullName = "task.$name",
                    name = name,
                    type = ApiType.DescriptionApi.ConfigurationItem(ConfigurationScopeKind.TASK),
                    availability = ApiAvailability.CONFIGURATION_ONLY
                )
            }
    }

    private fun deprecatedRootAliases(catalog: XMakeApiCatalog?): List<ApiModel> {
        // The API lister can omit aliases registered in the interpreter's _ROOTAPIS.
        // An empty registry means the dump could not verify which aliases still exist.
        val exported = catalog?.descriptionBuiltinApis.orEmpty().mapTo(mutableSetOf()) { it.value }
        val registry = catalog?.rootApiRegistrations.orEmpty()
        return SOURCE_VERIFIED_DEPRECATED_ROOT_APIS
            .filter { registry.isEmpty() || it in registry }
            .filterNot { it in exported }
            .map { name ->
                ApiModel(
                    fullName = name,
                    name = name,
                    type = ApiType.DescriptionApi.DeprecatedRootInterface,
                    availability = ApiAvailability.DESCRIPTION_AND_CONFIGURATION
                )
            }
    }

    private val SOURCE_VERIFIED_TASK_ITEMS = listOf("set_category", "set_menu", "on_run")
    private val SOURCE_VERIFIED_DEPRECATED_ROOT_APIS = listOf("add_subdirs", "add_subfiles")
}
