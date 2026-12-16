package io.xmake.lang.intellij.project

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.catalog.ProjectApiIndex
import io.xmake.lang.xmake.analysis.description.project.DescriptionModel
import io.xmake.lang.xmake.analysis.project.XMakeProjectAnalysis

internal class XMakeAnalysisService(project: Project) : XMakeProjectAnalysis {
    override val catalog: ProjectApiCatalog = ProjectApiIndex(project)

    override fun descriptionBindings(file: PsiFile): DescriptionBindings =
        DescriptionModel.forPlace(file)?.bindingsFor(file) ?: DescriptionBindings.EMPTY
}
