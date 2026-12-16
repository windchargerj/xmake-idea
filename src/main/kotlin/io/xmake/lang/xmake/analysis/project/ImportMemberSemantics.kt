package io.xmake.lang.xmake.analysis.project

import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.ImportedMemberCall
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.source.SemanticLocation
import io.xmake.lang.xmake.script.modules.ModulePath

/** What the project's imports bind: the members an imported module's receiver reaches, the
 *  callable APIs a file inherits, and where a binding is declared. */
internal interface ImportMemberSemantics {
    fun isImportedReceiver(file: XMakeFile, receiverName: String, place: PsiElement? = null): Boolean

    fun importedReceiverNames(file: XMakeFile, place: PsiElement? = null): List<String>

    fun inheritedCallableApis(file: XMakeFile, place: PsiElement? = null): List<ApiModel>

    @RequiresReadLock
    fun findReceiverBindingFacts(file: XMakeFile, receiverName: String, place: PsiElement? = null): ImportedModuleBindingFacts?

    fun findInheritedApi(file: XMakeFile, name: String, place: PsiElement? = null): ApiModel?

    @RequiresReadLock
    fun findReceiverBindingDeclarationElement(file: XMakeFile, receiverName: String, place: PsiElement? = null): PsiElement?

    fun resolveImportedReceiverMember(member: ImportedMemberCall): ApiResolutionResult?

    fun resolveReturnCaptureImportedMember(member: ImportedMemberCall, returnCaptureDeclaration: PsiElement): ApiResolutionResult?

    @RequiresReadLock
    fun findReturnCaptureMemberDeclarationElement(
        file: XMakeFile,
        returnCaptureDeclaration: PsiElement,
        receiverPath: String,
        memberName: String,
        place: PsiElement? = null
    ): PsiElement?

    @RequiresReadLock
    fun findImportedReceiverMemberDeclarationElement(
        file: XMakeFile,
        receiverName: String,
        receiverPath: String,
        memberName: String,
        place: PsiElement? = null
    ): PsiElement?
}

/** The facts an imported-module binding gives the identifier bound to it. */
internal data class ImportedModuleBindingFacts(
    val modulePath: ModulePath,
    val inferredType: XMakeType,
    val bindingLocation: SemanticLocation?
)
