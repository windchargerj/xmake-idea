package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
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
        val domainTypes = ConfigurationDomainType.forScopeKinds(
            catalog?.environment?.projectScopeKinds.orEmpty(),
        )

        val models = buildList {
            addAll(structuralModels(domainTypes))
            addAll(runtime.description)
            addAll(sourceVerifiedDeprecatedRootModels(snapshot))
            addAll(sourceVerifiedTaskModels(runtime.description, catalog))
            addAll(runtime.script)
        }
        return ProjectApiCatalogState.create(snapshot, models)
    }

    private fun structuralModels(domainTypes: List<ConfigurationDomainType>): List<ApiModel> = buildList {
        domainTypes.forEach { domainType ->
            val name = domainType.toDescriptionKeyword()
            add(
                ApiModel(
                    fullName = name,
                    name = name,
                    type = ApiType.DescriptionApi.ConfigurationDomainEntry(domainType),
                    availability = ApiAvailability.DESCRIPTION_ONLY
                ),
            )
        }

        add(
            ApiModel(
                fullName = DescriptionScopeCallClassifier.NAMESPACE_ENTRY_NAME,
                name = DescriptionScopeCallClassifier.NAMESPACE_ENTRY_NAME,
                type = ApiType.DescriptionApi.NamespaceEntry,
                availability = ApiAvailability.DESCRIPTION_ONLY
            ),
        )

        domainTypes.forEach { domainType ->
            val name = domainType.toDescriptionEndKeyword()
            add(
                ApiModel(
                    fullName = name,
                    name = name,
                    type = ApiType.DescriptionApi.ConfigurationDomainEnd(domainType),
                    availability = ApiAvailability.CONFIGURATION_ONLY
                ),
            )
        }

        add(
            ApiModel(
                fullName = DescriptionScopeCallClassifier.NAMESPACE_END_NAME,
                name = DescriptionScopeCallClassifier.NAMESPACE_END_NAME,
                type = ApiType.DescriptionApi.NamespaceEnd,
                availability = ApiAvailability.DESCRIPTION_ONLY
            ),
        )
    }

    private fun sourceVerifiedTaskModels(
        runtimeDescriptionModels: List<ApiModel>,
        catalog: XMakeApiCatalog?,
    ): List<ApiModel> {
        // A dump whose runtime source succeeded is authoritative: a task API it does not name
        // is one a newer xmake no longer has, and synthesizing it would hide the unknown
        // interface xmake itself reports. An older dump names no source status; the
        // source-verified fallback then fills the gap as before.
        if (catalog?.sourcesOk?.get("runtime_api_registrations") == true) return emptyList()
        val projectedFullNames = runtimeDescriptionModels.mapTo(mutableSetOf()) { it.fullName }
        return SOURCE_VERIFIED_TASK_ITEMS.mapNotNull { name ->
            val fullName = "task.$name"
            if (fullName in projectedFullNames) {
                null
            } else {
                ApiModel(
                    fullName = fullName,
                    name = name,
                    type = ApiType.DescriptionApi.ConfigurationItem(ConfigurationDomainType.TASK),
                    availability = ApiAvailability.CONFIGURATION_ONLY
                )
            }
        }
    }

    /** The root APIs the interpreter registers itself and the official lister leaves out. It
     *  builds `description_builtin_apis` from `interpreter.builtin_modules()` and
     *  `project.apis()`, and reads neither `_ROOTAPIS` nor the names
     *  `api_builtin_includes` generates, so the two aliases that call it are absent from every
     *  family it exports (`plugins/show/lists/apis.lua`,
     *  `core/base/interpreter.lua` lines 756-761 and 1972-1984). */
    private fun sourceVerifiedDeprecatedRootModels(
        snapshot: CatalogSnapshot<XMakeApiCatalog>,
    ): List<ApiModel> {
        val exportedBuiltinApis = (snapshot as? CatalogSnapshot.Ready)
            ?.value
            ?.descriptionBuiltinApis
            ?.mapTo(mutableSetOf()) { it.value }
            .orEmpty()
        // A dump that read the interpreter's root registry is authoritative: an alias the
        // registry no longer names is one a newer xmake removed, and a call to it must stay
        // unresolved exactly as xmake's own `unknown interface` says. A dump that read no
        // registry keeps the source-verified list, so an older dump loses nothing.
        val rootRegistry = (snapshot as? CatalogSnapshot.Ready)?.value?.rootApiRegistrations.orEmpty()
        return SOURCE_VERIFIED_DEPRECATED_ROOT_APIS
            .filter { rootRegistry.isEmpty() || it in rootRegistry }
            .mapNotNull { name ->
                if (name in exportedBuiltinApis) {
                    null
                } else {
                    ApiModel(
                        fullName = name,
                        name = name,
                        type = ApiType.DescriptionApi.DeprecatedRootInterface,
                        availability = ApiAvailability.DESCRIPTION_AND_CONFIGURATION
                    )
                }
            }
    }

    private val SOURCE_VERIFIED_TASK_ITEMS = listOf("set_category", "set_menu", "on_run")
    private val SOURCE_VERIFIED_DEPRECATED_ROOT_APIS = listOf("add_subdirs", "add_subfiles")
}
