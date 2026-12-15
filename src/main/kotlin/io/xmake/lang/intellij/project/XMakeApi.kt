package io.xmake.lang.intellij.project

import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.analysis.project.ImportMemberSemantics
import io.xmake.lang.xmake.analysis.project.ProjectModuleSemantics
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.resolution.UnqualifiedApiSemantics

/** The project service that composes the analysis of one project behind [XMakeProjectSemantics];
 *  the descriptor registers it for that contract. Each part answers its own questions. */
internal class XMakeApi private constructor(private val parts: ProjectAnalysisParts) :
    XMakeProjectSemantics,
    ProjectApiSemantics by parts.index,
    ImportMemberSemantics by parts.importMemberResolver,
    UnqualifiedApiSemantics by parts.unqualifiedApiLookup,
    ProjectModuleSemantics by parts.modules {

    constructor(project: Project) : this(ProjectAnalysisParts(project))
}
