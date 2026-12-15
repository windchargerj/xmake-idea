package io.xmake.lang.xmake.language

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.catalog.XMakeCatalogSource

/** The project's catalog, answered by the xmake in use. The accessor cannot sit beside
 *  [XMakeCatalogSource]: the catalog is a model of values and imports no platform, and the
 *  language layer is the lowest one that may. */
internal val Project.xmakeCatalogSource: XMakeCatalogSource
    get() = service()
