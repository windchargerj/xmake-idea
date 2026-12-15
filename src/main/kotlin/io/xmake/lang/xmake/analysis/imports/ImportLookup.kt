package io.xmake.lang.xmake.analysis.imports

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.imports.lookup.ImportLookupView
import io.xmake.lang.xmake.analysis.imports.lookup.InheritedApiExposures
import io.xmake.lang.xmake.analysis.imports.lookup.ResolvedImportModuleView
import io.xmake.lang.xmake.analysis.imports.lookup.cache.ImportLookupCacheViewAssembler
import io.xmake.lang.xmake.language.XMakeFile

class ImportLookup internal constructor(
    private val project: Project,
) {

    fun viewAt(
        file: XMakeFile,
        place: PsiElement? = null
    ): ImportLookupView =
        ReadAction.computeBlocking<ImportLookupView, RuntimeException> {
            check(!project.isDisposed) { "Import lookup project must be active" }
            check(file.project === project) { "Import lookup file must belong to its project" }
            check(file.isValid) { "Import lookup file must be valid" }
            check(place == null || (place.project === project && place.isValid)) {
                "Import lookup place must be valid and belong to its project"
            }
            ImportLookupCacheViewAssembler.forFile(file).viewAt(place)
        }

    fun listInheritedModules(
        file: XMakeFile,
        place: PsiElement? = null
    ): List<ResolvedImportModuleView> =
        viewAt(file, place).inheritedModules

    fun findReceiverModule(
        file: XMakeFile,
        receiverName: String,
        place: PsiElement? = null
    ): ResolvedImportModuleView? =
        viewAt(file, place).resolveReceiverModule(receiverName)

    fun findInheritedApiExposures(
        file: XMakeFile,
        name: String,
        place: PsiElement? = null
    ): InheritedApiExposures? =
        viewAt(file, place).resolveInheritedApiExposures(name)
}
