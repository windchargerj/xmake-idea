package io.xmake.lang.intellij.project

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.analysis.catalog.ProjectApiIndex
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.analysis.imports.ImportLookup
import io.xmake.lang.xmake.analysis.lookup.UnqualifiedApiSemantics
import io.xmake.lang.xmake.analysis.project.ImportMemberSemantics
import io.xmake.lang.xmake.analysis.project.ProjectModuleSemantics
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.resolution.identifier.ImportMemberResolver
import io.xmake.lang.xmake.analysis.resolution.identifier.UnqualifiedApiLookup
import io.xmake.lang.xmake.analysis.resolution.identifier.VisibleModuleLookup

/** The descriptor binds [XMakeProjectSemantics] to this service. Each delegate shares the same project index. */
internal class XMakeApi private constructor(parts: ProjectAnalysisParts) :
    XMakeProjectSemantics,
    ProjectApiSemantics by parts.index,
    ImportMemberSemantics by parts.importMemberResolver,
    UnqualifiedApiSemantics by parts.unqualifiedApiLookup,
    ProjectModuleSemantics by parts.modules {

    constructor(project: Project) : this(ProjectAnalysisParts(project))
}

/** Resolve the index once and share one import lookup across module, member and unqualified calls. */
internal class ProjectAnalysisParts(project: Project) {
    val index: ProjectApiIndex = project.service<ProjectApiIndex>()

    val importLookup: ImportLookup = ImportLookup(project)

    val modules: ProjectModuleSemantics = VisibleModuleLookup(
        index = this::index,
        importLookup = this::importLookup
    )

    val importMemberResolver: ImportMemberResolver = ImportMemberResolver(index, importLookup)

    val unqualifiedApiLookup: UnqualifiedApiLookup = UnqualifiedApiLookup(index, importLookup)
}
