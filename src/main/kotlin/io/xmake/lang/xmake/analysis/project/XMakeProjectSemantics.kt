package io.xmake.lang.xmake.analysis.project

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.analysis.resolution.UnqualifiedApiSemantics

/** The analysis of one project as one contract: what its catalog answers, what its imports
 *  bind, what its modules expose and what an unqualified name resolves to. A feature reaches
 *  it as [xmakeApi]. */
internal interface XMakeProjectSemantics : ProjectApiSemantics, ImportMemberSemantics, UnqualifiedApiSemantics, ProjectModuleSemantics

/** The analysis of the project: the service the descriptor registers for [XMakeProjectSemantics]. */
internal val Project.xmakeApi: XMakeProjectSemantics
    get() = service()
