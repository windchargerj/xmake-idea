package io.xmake.lang.intellij.project

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.analysis.catalog.ProjectApiIndex
import io.xmake.lang.xmake.analysis.imports.ImportLookup
import io.xmake.lang.xmake.analysis.project.ProjectModuleSemantics
import io.xmake.lang.xmake.analysis.resolution.identifier.ImportMemberResolver
import io.xmake.lang.xmake.analysis.resolution.identifier.UnqualifiedApiLookup
import io.xmake.lang.xmake.analysis.resolution.identifier.VisibleModuleLookup

/** The parts of one project's analysis, each built the first time it is asked for. */
internal class ProjectAnalysisParts(project: Project) {
    val index: ProjectApiIndex by lazy { project.service<ProjectApiIndex>() }

    val importLookup: ImportLookup by lazy { ImportLookup(project) }

    val modules: ProjectModuleSemantics = VisibleModuleLookup(
        index = { this.index },
        importLookup = { this.importLookup }
    )

    val importMemberResolver: ImportMemberResolver by lazy { ImportMemberResolver(index, importLookup) }

    val unqualifiedApiLookup: UnqualifiedApiLookup by lazy { UnqualifiedApiLookup(index, importLookup) }
}
