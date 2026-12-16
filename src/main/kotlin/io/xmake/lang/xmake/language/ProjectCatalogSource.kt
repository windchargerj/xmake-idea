package io.xmake.lang.xmake.language

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.catalog.XMakeCatalogSource

/** Keep IntelliJ service lookup outside the platform-independent catalog model. */
internal val Project.xmakeCatalogSource: XMakeCatalogSource
    get() = service()
