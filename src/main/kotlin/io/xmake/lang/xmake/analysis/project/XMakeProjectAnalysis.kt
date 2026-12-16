package io.xmake.lang.xmake.analysis.project

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog

internal interface XMakeProjectAnalysis {
    val catalog: ProjectApiCatalog
    val imports: ProjectImports
    val modules: ProjectModules
    val names: ProjectNames

    /** Execution facts only. Building these must never require a scope snapshot. */
    fun descriptionBindings(file: PsiFile): DescriptionBindings
}

internal val Project.xmakeAnalysis: XMakeProjectAnalysis
    get() = service()
