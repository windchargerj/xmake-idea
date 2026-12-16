package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.openapi.application.ApplicationManager
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.shape.LuaAssignmentInitializerShapes
import io.xmake.lang.lua.psi.shape.LuaDirectExpressionShapes
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.imports.ImportLookup
import io.xmake.lang.xmake.analysis.imports.lookup.ModuleInScope
import io.xmake.lang.xmake.analysis.project.ProjectImports
import io.xmake.lang.xmake.analysis.project.ImportedModuleBindingFacts
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.ImportedMemberCall
import io.xmake.lang.xmake.analysis.types.toXMakeType
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile

/**
 * Resolves imported module members and inherited callable APIs.
 *
 * Handles receiver-based member resolution, return-capture binding resolution,
 * and declaration element lookup for imported modules.
 */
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
    ): ImportedModuleBindingFacts? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (!isValidLookupContext(file, place)) return null
        val module = imports.findReceiverModule(file, receiverName, place) ?: return null
        return ImportedModuleBindingFacts(
            modulePath = module.modulePath,
            inferredType = module.kind.toXMakeType(module.modulePath),
        )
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

    override fun resolveImportedReceiverMember(member: ImportedMemberCall): ApiResolutionResult? {
        val module = imports.findReceiverModule(member.file, member.receiverPath.substringBefore('.'), member.place)
            ?: return null
        return memberLookup.resolve(module, member.receiverPath, member.memberName, member.context)
    }

    override fun resolveReturnCaptureImportedMember(
        member: ImportedMemberCall,
        returnCaptureDeclaration: PsiElement
    ): ApiResolutionResult? {
        val module = returnCaptureModule(member.file, member.place, returnCaptureDeclaration) ?: return null
        return memberLookup.resolve(module, member.receiverPath, member.memberName, member.context)
    }

    @RequiresReadLock
    override fun findReturnCaptureMemberDeclarationElement(
        file: XMakeFile,
        returnCaptureDeclaration: PsiElement,
        receiverPath: String,
        memberName: String,
        place: PsiElement?
    ): PsiElement? {
        if (!isValidLookupContext(file, place)) return null
        val module = returnCaptureModule(file, place, returnCaptureDeclaration) ?: return null
        return memberLookup.findDeclarationElement(module, receiverPath, memberName)
    }

    private fun returnCaptureModule(
        file: XMakeFile,
        place: PsiElement?,
        returnCaptureDeclaration: PsiElement
    ): ModuleInScope? {
        val declaration = returnCaptureDeclaration as? LuaIdentifier ?: return null
        val initializer = LuaAssignmentInitializerShapes.initializerExpression(declaration) ?: return null
        val importCall = LuaDirectExpressionShapes.functionCall(initializer) ?: return null
        return imports.viewAt(file, place).resolveReturnCaptureModule(importCall)
    }

    @RequiresReadLock
    override fun findImportedReceiverMemberDeclarationElement(
        file: XMakeFile,
        receiverName: String,
        receiverPath: String,
        memberName: String,
        place: PsiElement?
    ): PsiElement? {
        val module = imports.findReceiverModule(file, receiverName, place) ?: return null
        return memberLookup.findDeclarationElement(module, receiverPath, memberName)
    }

    private fun isValidLookupContext(file: XMakeFile, place: PsiElement?): Boolean =
        !file.project.isDisposed &&
            file.isValid &&
            (place == null || (place.project === file.project && place.isValid))
}
