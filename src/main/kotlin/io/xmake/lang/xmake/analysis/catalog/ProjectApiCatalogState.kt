package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog

/** Project API models plus the runtime-catalog knowledge that produced them. */
internal class ProjectApiCatalogState private constructor(
    val runtimeCatalog: CatalogSnapshot<XMakeApiCatalog>,
    val models: List<ApiModel>,
) {
    val revision: Long
        get() = runtimeCatalog.revision.value

    companion object {
        fun create(
            runtimeCatalog: CatalogSnapshot<XMakeApiCatalog>,
            models: List<ApiModel>,
        ): ProjectApiCatalogState = ProjectApiCatalogState(runtimeCatalog, models.toList())
    }
}
