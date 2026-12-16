package io.xmake.lang.xmake.analysis.imports

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.imports.lookup.ImportsInScope
import io.xmake.lang.xmake.analysis.imports.lookup.ModuleInScope
import io.xmake.lang.xmake.analysis.imports.lookup.cache.FileImportCache
import io.xmake.lang.xmake.analysis.imports.syntax.PsiScriptImportCallParser
import io.xmake.lang.xmake.analysis.lookup.ImportedModuleBinding
import io.xmake.lang.xmake.catalog.api.ApiModel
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

    fun findReceiverModule(
        file: XMakeFile,
        receiverName: String,
        place: PsiElement? = null
    ): ModuleInScope? =
        viewAt(file, place).resolveReceiverModule(receiverName)

    fun findInheritedApi(
        file: XMakeFile,
        name: String,
        place: PsiElement? = null
    ): ApiModel? =
        viewAt(file, place).resolveInheritedApi(name)
}

/** A captured value belongs to its initializer, even if the receiver is later rebound. */
@RequiresReadLock
internal fun LuaFunctionCall.importedValue(): ImportedModuleBinding? {
    if (!PsiScriptImportCallParser.isImportCall(this)) return null
    val file = containingFile as? XMakeFile ?: return null
    val declaration = PsiScriptImportCallParser.parseDeclaration(this).getOrNull() ?: return null
    if (declaration.spec.tryImport) return null
    return FileImportCache.forFile(file).bindingFor(declaration)?.exports
}
