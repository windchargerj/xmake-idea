package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.openapi.application.ApplicationManager
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.imports.ImportLookup
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.ImportedModuleBinding
import io.xmake.lang.xmake.analysis.project.ProjectImports
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile

internal class ImportMemberResolver(
    lookup: ProjectApiCatalog,
    private val imports: ImportLookup
) : ProjectImports {

    private val memberLookup = ImportedModuleMemberLookup(lookup)

    override fun isImportedReceiver(
        file: XMakeFile,
        receiverName: String,
        place: PsiElement?
    ): Boolean = imports.findReceiverModule(file, receiverName, place) != null

    override fun importedReceiverNames(
        file: XMakeFile,
        place: PsiElement?
    ): List<String> =
        imports.viewAt(file, place).importedNames

    override fun inheritedCallableApis(
        file: XMakeFile,
        place: PsiElement?
    ): List<ApiModel> =
        imports.viewAt(file, place).inheritedCallableApis

    @RequiresReadLock
    override fun findReceiverBindingFacts(
        file: XMakeFile,
        receiverName: String,
        place: PsiElement?
    ): ImportedModuleBinding? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (!isValidLookupContext(file, place)) return null
        return imports.findReceiverModule(file, receiverName, place)
    }

    override fun findInheritedApi(
        file: XMakeFile,
        name: String,
        place: PsiElement?
    ): ApiModel? =
        imports.findInheritedApi(file, name, place)

    @RequiresReadLock
    override fun findReceiverBindingDeclarationElement(
        file: XMakeFile,
        receiverName: String,
        place: PsiElement?
    ): PsiElement? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (!isValidLookupContext(file, place)) return null
        return imports.viewAt(file, place).receiverImportCall(receiverName)
    }

    override fun resolveMember(
        module: ImportedModuleBinding,
        receiverPath: String,
        memberName: String,
        context: ApiLookupView,
    ): ApiResolutionResult = memberLookup.resolve(module, receiverPath, memberName, context)

    private fun isValidLookupContext(file: XMakeFile, place: PsiElement?): Boolean =
        !file.project.isDisposed &&
            file.isValid &&
            (place == null || (place.project === file.project && place.isValid))
}
