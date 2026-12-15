package io.xmake.lang.xmake.analysis.context

import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.catalog.CatalogSnapshot
import io.xmake.lang.xmake.language.xmakeCatalogSource

/** The scope kinds the project's catalog reports; empty until xmake answered. */
internal fun projectScopeKinds(project: Project): List<String> =
    (project.xmakeCatalogSource.apiCatalog() as? CatalogSnapshot.Ready)
        ?.value
        ?.environment
        ?.projectScopeKinds
        .orEmpty()
