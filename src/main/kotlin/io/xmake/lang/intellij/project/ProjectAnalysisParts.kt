package io.xmake.lang.intellij.project

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.analysis.catalog.ProjectApiIndex
import io.xmake.lang.xmake.analysis.imports.ImportLookup
import io.xmake.lang.xmake.analysis.project.ProjectModuleSemantics
import io.xmake.lang.xmake.analysis.resolution.identifier.ImportMemberResolver
import io.xmake.lang.xmake.analysis.resolution.identifier.UnqualifiedApiLookup
import io.xmake.lang.xmake.analysis.resolution.identifier.VisibleModuleLookup

/** The parts of one project's analysis, composed when the project API service is created. */
internal class ProjectAnalysisParts(project: Project) {
    val index: ProjectApiIndex = project.service<ProjectApiIndex>()

    val importLookup: ImportLookup = ImportLookup(project)

    val modules: ProjectModuleSemantics = VisibleModuleLookup(
        index = { this.index },
        importLookup = { this.importLookup }
    )

    val importMemberResolver: ImportMemberResolver = ImportMemberResolver(index, importLookup)

    val unqualifiedApiLookup: UnqualifiedApiLookup = UnqualifiedApiLookup(index, importLookup)
}
