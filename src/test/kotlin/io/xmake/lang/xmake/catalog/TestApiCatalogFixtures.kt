package io.xmake.lang.xmake.catalog

import io.xmake.lang.xmake.analysis.catalog.ProjectApiModelComposition
import io.xmake.lang.xmake.analysis.catalog.ProjectApiModelIndex
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.project.language.XMakeApis
import io.xmake.project.language.toApiCatalog

internal fun XMakeApis.toTestCatalog(): XMakeApiCatalog = toApiCatalog()

internal fun buildProjectApiIndex(apis: XMakeApis): ProjectApiModelIndex {
    val snapshot = CatalogSnapshot.Ready(
        value = apis.toTestCatalog(),
        revision = CatalogRevision(1),
    )
    return ProjectApiModelIndex.build(ProjectApiModelComposition.compose(snapshot).models)
}
