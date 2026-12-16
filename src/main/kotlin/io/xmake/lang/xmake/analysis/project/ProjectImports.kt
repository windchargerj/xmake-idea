package io.xmake.lang.xmake.analysis.project

import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.ImportedModuleBinding
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile

/** What the project's imports bind: the members an imported module's receiver reaches, the
 *  callable APIs a file inherits, and where a binding is declared. */
internal interface ProjectImports {
    fun isImportedReceiver(file: XMakeFile, receiverName: String, place: PsiElement? = null): Boolean

    fun importedReceiverNames(file: XMakeFile, place: PsiElement? = null): List<String>

    fun inheritedCallableApis(file: XMakeFile, place: PsiElement? = null): List<ApiModel>

    @RequiresReadLock
    fun findReceiverBindingFacts(file: XMakeFile, receiverName: String, place: PsiElement? = null): ImportedModuleBinding?

    fun findInheritedApi(file: XMakeFile, name: String, place: PsiElement? = null): ApiModel?

    @RequiresReadLock
    fun findReceiverBindingDeclarationElement(file: XMakeFile, receiverName: String, place: PsiElement? = null): PsiElement?

    fun resolveMember(
        module: ImportedModuleBinding,
        receiverPath: String,
        memberName: String,
        context: ApiLookupView,
    ): ApiResolutionResult
}
