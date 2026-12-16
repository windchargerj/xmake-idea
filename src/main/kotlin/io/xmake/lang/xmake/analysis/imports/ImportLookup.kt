package io.xmake.lang.xmake.analysis.imports

import com.intellij.openapi.application.ReadAction
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.imports.lookup.ImportsInScope
import io.xmake.lang.xmake.analysis.imports.lookup.cache.FileImportCache
import io.xmake.lang.xmake.analysis.imports.syntax.PsiScriptImportCallParser
import io.xmake.lang.xmake.analysis.lookup.ImportedModuleBinding
import io.xmake.lang.xmake.language.XMakeFile

internal fun XMakeFile.importsAt(place: PsiElement? = null): ImportsInScope =
    ReadAction.computeBlocking<ImportsInScope, RuntimeException> {
        check(isValid && !project.isDisposed) { "Import lookup requires a valid file in an active project" }
        check(place == null || (place.isValid && place.project === project)) {
            "Import lookup place must be valid and belong to the file's project"
        }
        FileImportCache.forFile(this).importsAt(place)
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
