package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.openapi.application.ApplicationManager
import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.shape.LuaAssignmentInitializerShapes
import io.xmake.lang.lua.psi.shape.LuaDirectExpressionShapes
import io.xmake.lang.xmake.analysis.catalog.ProjectApiSemantics
import io.xmake.lang.xmake.analysis.imports.ImportLookup
import io.xmake.lang.xmake.analysis.imports.lookup.ImportBindingSite
import io.xmake.lang.xmake.analysis.imports.lookup.ImportNameResolution
import io.xmake.lang.xmake.analysis.imports.lookup.ModuleInScope
import io.xmake.lang.xmake.analysis.location.toSemanticLocation
import io.xmake.lang.xmake.analysis.project.ImportMemberSemantics
import io.xmake.lang.xmake.analysis.project.ImportedModuleBindingFacts
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.ImportedMemberCall
import io.xmake.lang.xmake.analysis.types.toXMakeType
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.language.source.SemanticLocation

/**
 * Resolves imported module members and inherited callable APIs.
 *
 * Handles receiver-based member resolution, return-capture binding resolution,
 * and declaration element lookup for imported modules.
 */
internal class ImportMemberResolver(
    lookup: ProjectApiSemantics,
    private val imports: ImportLookup
) : ImportMemberSemantics {

    private val memberLookup: ImportedModuleMemberLookup by lazy {
        ImportedModuleMemberLookup(
            lookup
        )
    }

    override fun isImportedReceiver(
        file: XMakeFile,
        receiverName: String,
        place: PsiElement?
    ): Boolean = imports.findReceiverModule(file, receiverName, place) != null

    override fun importedReceiverNames(
        file: XMakeFile,
        place: PsiElement?
    ): List<String> =
        imports.viewAt(file, place)
            .importedModules
            .flatMap { it.namesInScope }
            .distinct()

    override fun inheritedCallableApis(
        file: XMakeFile,
        place: PsiElement?
    ): List<ApiModel> =
        imports.listInheritedModules(file, place)
            .flatMap { it.apis }
            .distinctBy { it.fullName }

    @RequiresReadLock
    override fun findReceiverBindingFacts(
        file: XMakeFile,
        receiverName: String,
        place: PsiElement?
    ): ImportedModuleBindingFacts? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (!isValidLookupContext(file, place)) return null
        val view = imports.viewAt(file, place)
        val destinations = view.resolveReceiverName(receiverName)
        val primary = destinations?.primary ?: return null
        val bindingLocation = view.importCallOf(primary).toSemanticLocation()
        return primary.toImportedModuleBindingFacts(bindingLocation)
    }

    override fun findInheritedApi(
        file: XMakeFile,
        name: String,
        place: PsiElement?
    ): ApiModel? =
        imports.findInheritedApiExposures(file, name, place)
            ?.primary

    @RequiresReadLock
    override fun findReceiverBindingDeclarationElement(
        file: XMakeFile,
        receiverName: String,
        place: PsiElement?
    ): PsiElement? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        if (!isValidLookupContext(file, place)) return null
        val view = imports.viewAt(file, place)
        val primary = view.resolveReceiverName(receiverName)?.primary ?: return null
        return view.importCallOf(primary)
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

private fun ImportNameResolution.returnCaptureModule(): ModuleInScope? =
    (sequenceOf(primary) + shadowed.asSequence() + conflicts.asSequence())
        .firstOrNull { destination -> destination.isReturnCapture }
        ?.module

private fun ImportBindingSite.toImportedModuleBindingFacts(
    bindingLocation: SemanticLocation?
): ImportedModuleBindingFacts =
    ImportedModuleBindingFacts(
        modulePath = module.modulePath,
        inferredType = module.kind.toXMakeType(module.modulePath),
        bindingLocation = bindingLocation
    )
