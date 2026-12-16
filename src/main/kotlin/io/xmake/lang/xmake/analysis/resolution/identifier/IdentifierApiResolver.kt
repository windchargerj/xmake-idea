package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.analysis.calls.LuaCallChainDetector
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.analysis.calls.isNestedCallQualifier
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.lookup.ImportedMemberCall
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.symbol.visible.resolution.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.symbol.visible.xmake.XMakeVisibleOverlaySymbolResolver
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePath

internal class IdentifierApiResolver(
    private val identifier: LuaIdentifier,
    private val context: ApiLookupView
) {
    private val api: XMakeProjectSemantics get() = identifier.project.xmakeApi

    fun resolve(): ApiResolutionResult {
        val selector = identifier.qualifiedApiSelector(context)
        if (selector != null) {
            val result = api.resolveQualifiedSelector(selector, context)
            if (result is ApiResolutionResult.Resolved) return result
        } else if (!LuaIdentifierRoles.isMemberName(identifier)) {
            // Only bare names participate in lexical lookup.
            when (val symbol = VisibleSymbolResolver.resolve(identifier, context)) {
                is VisibleSymbol.InheritedApi -> return ApiResolutionResult.Resolved(symbol.api)
                is VisibleSymbol.BuiltinApi -> return ApiResolutionResult.Resolved(symbol.api)
                is VisibleSymbol.BuiltinModule,
                is VisibleSymbol.Local,
                is VisibleSymbol.ImportedModule -> return ApiResolutionResult.NotFound
                null -> Unit
            }
        }

        return resolveImportedMember() ?: ApiResolutionResult.NotFound
    }

    fun isUnresolvedCall(): Boolean {
        if (!LuaIdentifierRoles.isFunctionCall(identifier)) return false
        if (XMakeVisibleOverlaySymbolResolver.hasDescriptionGlobal(identifier, context)) return false
        if (resolve() is ApiResolutionResult.Resolved) return false

        val access = LuaMemberAccessDetector.findDirectMemberAccess(identifier) ?: return true
        return when (val receiver = IdentifierTypeInference.inferType(access.receiver, context)) {
            null, XMakeType.Unknown -> isUnknownVisibleModuleFunction()
            is XMakeType.Module -> !receiver.hasUnknownMembers
            else -> true
        }
    }

    private fun resolveImportedMember(): ApiResolutionResult? {
        val file = identifier.containingFile as? XMakeFile ?: return null
        if (!context.isScript) {
            return null
        }
        val call = identifier.qualifiedMemberCall(context) ?: return null
        val member = ImportedMemberCall(
            file = file,
            receiverPath = call.receiverPath,
            memberName = call.memberName,
            context = context,
            place = identifier,
        )

        val receiverBinding = call.receiverSymbol as? VisibleSymbol.Local
        if (receiverBinding != null) {
            return api.resolveReturnCaptureImportedMember(member, returnCaptureDeclaration = receiverBinding.declaration)
        }

        if (call.memberSeparator != ".") {
            val receiverType = IdentifierTypeInference.inferType(call.receiver, context)
            if (receiverType is XMakeType.Module) return null
        }

        val importedResolution = api.resolveImportedReceiverMember(member)
        if (importedResolution != null) {
            return importedResolution
        }

        val suffix = call.receiverPath.substringAfter('.', "")
        val syntheticModulePath = (call.receiverSymbol as? VisibleSymbol.ImportedModule)?.let { module ->
            if (suffix.isEmpty()) module.modulePath.value else "${module.modulePath}.$suffix"
        }
        val visibleModulePath = syntheticModulePath
            ?: api.resolveVisibleModulePath(call.receiverPath, context, file, identifier)
            ?: return null

        return api.resolveQualifiedSelector(
            QualifiedApiSelector.ModuleFunction(
                modulePath = ModulePath(visibleModulePath),
                functionName = call.memberName
            ),
            context
        )
    }

    @RequiresReadLock
    fun findImportedMemberDeclaration(): PsiElement? {
        val file = identifier.containingFile as? XMakeFile ?: return null
        if (!context.isScript) {
            return null
        }
        val call = identifier.qualifiedMemberCall(context) ?: return null
        val receiver = call.receiverSymbol
        if (receiver is VisibleSymbol.Local) {
            return api.findReturnCaptureMemberDeclarationElement(
                file = file,
                returnCaptureDeclaration = receiver.declaration,
                receiverPath = call.receiverPath,
                memberName = call.memberName,
                place = identifier
            )
        }
        return api.findImportedReceiverMemberDeclarationElement(
            file = file,
            receiverName = call.receiverPath.substringBefore('.'),
            receiverPath = call.receiverPath,
            memberName = call.memberName,
            place = identifier
        )
    }

    private fun isUnknownVisibleModuleFunction(): Boolean {
        val file = identifier.containingFile as? XMakeFile ?: return false
        val call = identifier.qualifiedMemberCall(context) ?: return false
        if (call.receiverSymbol is VisibleSymbol.Local) {
            return false
        }

        val receiverModuleType = call.receiverSymbol?.inferredType as? XMakeType.Module
        if (receiverModuleType?.hasUnknownMembers == true) {
            return false
        }

        return call.receiverPath
            .split('.')
            .runningFold("") { prefix, segment ->
                if (prefix.isEmpty()) segment else "$prefix.$segment"
            }
            .drop(1)
            .any { prefix -> api.isVisibleModule(prefix, context, file, identifier) }
    }

    fun isUnresolvedNestedQualifier(): Boolean {
        if (!identifier.isNestedCallQualifier) {
            return false
        }

        val chain = LuaCallChainDetector.resolve(identifier) ?: return false
        if (chain.identifiers.firstOrNull() !== identifier) {
            return false
        }

        if (hasVisibleLuaOrSyntheticDeclaration()) {
            return false
        }
        val file = identifier.containingFile as? XMakeFile ?: return false
        if (IdentifierTypeInference.inferType(identifier, context) != null) {
            return false
        }
        return !api.isVisibleModulePath(identifier.text, context, file, identifier)
    }

    private fun hasVisibleLuaOrSyntheticDeclaration(): Boolean {
        if (LuaIdentifierRoles.isGotoLabelReference(identifier)) {
            return LuaLabelVisibility.resolveLabelReference(identifier) != null
        }
        if (LuaIdentifierRoles.isLabel(identifier)) {
            return true
        }
        return LuaNameVisibility.resolveBinding(
            identifier,
            includeEnvironment = context.includesEnvironmentBindings,
        ) != null ||
                XMakeVisibleOverlaySymbolResolver.hasSyntheticDeclaration(identifier, context)
    }
}
