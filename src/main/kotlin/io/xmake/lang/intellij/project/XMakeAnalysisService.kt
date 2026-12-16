package io.xmake.lang.intellij.project

import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile
import io.xmake.lang.xmake.analysis.calls.DescriptionBindings
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.catalog.ProjectApiIndex
import io.xmake.lang.xmake.analysis.description.project.DescriptionModel
import io.xmake.lang.xmake.analysis.imports.ImportLookup
import io.xmake.lang.xmake.analysis.names.XMakeNames
import io.xmake.lang.xmake.analysis.project.ProjectImports
import io.xmake.lang.xmake.analysis.project.ProjectModules
import io.xmake.lang.xmake.analysis.project.ProjectNames
import io.xmake.lang.xmake.analysis.project.XMakeProjectAnalysis
import io.xmake.lang.xmake.analysis.resolution.identifier.ImportMemberResolver
import io.xmake.lang.xmake.analysis.resolution.identifier.VisibleModuleLookup

/** Project analysis shares the catalog and a single import lookup. */
internal class XMakeAnalysisService(project: Project) : XMakeProjectAnalysis {
    private val importLookup = ImportLookup(project)
    override val catalog: ProjectApiCatalog = ProjectApiIndex(project)
    override val imports: ProjectImports = ImportMemberResolver(catalog, importLookup)
    override val modules: ProjectModules = VisibleModuleLookup(catalog, importLookup)
    override val names: ProjectNames = XMakeNames(catalog, imports, modules)

    override fun descriptionBindings(file: PsiFile): DescriptionBindings =
        DescriptionModel.forPlace(file)?.bindingsFor(file) ?: DescriptionBindings.EMPTY
}
