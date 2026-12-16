package io.xmake.lang.xmake.analysis.project

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog

internal interface XMakeProjectAnalysis {
    val catalog: ProjectApiCatalog
    val imports: ProjectImports
    val modules: ProjectModules
    val names: ProjectNames
}

internal val Project.xmakeAnalysis: XMakeProjectAnalysis
    get() = service()
