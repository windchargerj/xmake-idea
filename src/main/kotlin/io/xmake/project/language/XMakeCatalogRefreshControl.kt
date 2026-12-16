package io.xmake.project.language

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.catalog.XMakeCatalogSource

/** Project UI controls for the same runtime that supplies the language catalogs. */
internal interface XMakeCatalogRefreshControl {
    fun requestRefresh()

    fun lastRefreshResult(): String

    fun editorsShowNoXmake(): Boolean
}

/** A read-only catalog source may have no refresh controls. */
internal val Project.xmakeCatalogRefreshControl: XMakeCatalogRefreshControl?
    get() = service<XMakeCatalogSource>() as? XMakeCatalogRefreshControl
