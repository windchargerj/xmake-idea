package io.xmake.lang.xmake.analysis.imports

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import io.xmake.lang.xmake.analysis.imports.lookup.ImportsInScope
import io.xmake.lang.xmake.analysis.imports.lookup.InheritedApiExposures
import io.xmake.lang.xmake.analysis.imports.lookup.ModuleInScope
import io.xmake.lang.xmake.analysis.imports.lookup.cache.FileImportCache
import io.xmake.lang.xmake.language.XMakeFile

class ImportLookup internal constructor(
    private val project: Project,
) {

    fun viewAt(
        file: XMakeFile,
        place: PsiElement? = null
    ): ImportsInScope =
        ReadAction.computeBlocking<ImportsInScope, RuntimeException> {
            check(!project.isDisposed) { "Import lookup project must be active" }
            check(file.project === project) { "Import lookup file must belong to its project" }
            check(file.isValid) { "Import lookup file must be valid" }
            check(place == null || (place.project === project && place.isValid)) {
                "Import lookup place must be valid and belong to its project"
            }
            FileImportCache.forFile(file).importsAt(place)
        }

    fun listInheritedModules(
        file: XMakeFile,
        place: PsiElement? = null
    ): List<ModuleInScope> =
        viewAt(file, place).inheritedModules

    fun findReceiverModule(
        file: XMakeFile,
        receiverName: String,
        place: PsiElement? = null
    ): ModuleInScope? =
        viewAt(file, place).resolveReceiverModule(receiverName)

    fun findInheritedApiExposures(
        file: XMakeFile,
        name: String,
        place: PsiElement? = null
    ): InheritedApiExposures? =
        viewAt(file, place).resolveInheritedApiExposures(name)
}
