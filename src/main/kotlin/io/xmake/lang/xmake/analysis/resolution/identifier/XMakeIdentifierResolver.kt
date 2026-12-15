package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.psi.PsiElement
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.analysis.LuaNameVisibilityResolver
import io.xmake.lang.lua.analysis.calls.LuaCallChainDetector
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.analysis.calls.isNestedCallQualifier
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.resolution.ApiResolutionResult
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.symbol.visible.resolution.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.symbol.visible.xmake.XMakeVisibleOverlaySymbolResolver
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.language.XMakeFile

internal object XMakeIdentifierResolver {

    fun resolveIdentifier(
        api: XMakeProjectSemantics,
        identifier: LuaIdentifier,
        context: ApiLookupView
    ): ApiResolutionResult {
        val qualifiedSelector = identifier.qualifiedApiSelector(context)
        return if (qualifiedSelector != null) {
            when (val qualifiedResolution = api.resolveQualifiedSelector(qualifiedSelector, context)) {
                is ApiResolutionResult.Resolved -> qualifiedResolution
                is ApiResolutionResult.NotFound ->
                    XMakeImportedModuleMemberResolver.resolveImportedModuleMember(
                        api,
                        identifier,
                        context
                    )
                        ?: ApiResolutionResult.NotFound
            }
        } else if (LuaIdentifierRoles.isMemberName(identifier)) {
            XMakeImportedModuleMemberResolver.resolveImportedModuleMember(
                api,
                identifier,
                context
            )
                ?: ApiResolutionResult.NotFound
        } else {
            when (val symbol = VisibleSymbolResolver.resolve(identifier, context)) {
                is VisibleSymbol.InheritedApi ->
                    return ApiResolutionResult.Resolved(symbol.api)

                is VisibleSymbol.BuiltinApi ->
                    return ApiResolutionResult.Resolved(symbol.api)

                is VisibleSymbol.BuiltinModule ->
                    return ApiResolutionResult.NotFound

                is VisibleSymbol.Local,
                is VisibleSymbol.ImportedModule -> {
                    // Local variables shadow xmake API names (Lua runtime behavior confirmed via sandbox.lua)
                    return ApiResolutionResult.NotFound
                }

                null -> Unit
            }
            XMakeImportedModuleMemberResolver.resolveImportedModuleMember(
                api,
                identifier,
                context
            )
                ?: ApiResolutionResult.NotFound
        }
    }

    fun isUnresolvedApiCall(api: XMakeProjectSemantics, identifier: LuaIdentifier, context: ApiLookupView): Boolean {
        if (!LuaIdentifierRoles.isFunctionCall(identifier)) {
            return false
        }
        if (XMakeVisibleOverlaySymbolResolver.hasDescriptionGlobal(identifier, context)) {
            return false
        }

        return when (resolveIdentifier(api, identifier, context)) {
            is ApiResolutionResult.Resolved -> false
            is ApiResolutionResult.NotFound -> {
                val memberAccess = LuaMemberAccessDetector.findDirectMemberAccess(identifier)
                if (memberAccess != null) {
                    val receiverType = IdentifierTypeInference.inferType(memberAccess.receiver, context)
                    if (receiverType == null || receiverType == XMakeType.Unknown) {
                        return isUnknownVisibleModuleFunction(api, identifier, context)
                    }
                    if (receiverType is XMakeType.Module && receiverType.hasUnknownMembers) {
                        return false
                    }
                }
                true
            }
        }
    }

    @RequiresReadLock
    fun resolveVirtualDeclarationElement(
        api: XMakeProjectSemantics,
        identifier: LuaIdentifier,
        context: ApiLookupView
    ): PsiElement? {
        val file = identifier.containingFile as? XMakeFile ?: return null
        if (!context.isScript) {
            return null
        }
        val call = identifier.qualifiedMemberCall(context) ?: return null
        if (call.receiverSymbol is VisibleSymbol.Local) {
            return null
        }
        return api.findImportedReceiverMemberDeclarationElement(
            file = file,
            receiverName = call.receiverPath.substringBefore('.'),
            receiverPath = call.receiverPath,
            memberName = call.memberName,
            place = identifier
        )
    }

    private fun isUnknownVisibleModuleFunction(
        api: XMakeProjectSemantics,
        identifier: LuaIdentifier,
        context: ApiLookupView
    ): Boolean {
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

    fun isUnresolvedNestedQualifier(api: XMakeProjectSemantics, identifier: LuaIdentifier, context: ApiLookupView): Boolean {
        if (!identifier.isNestedCallQualifier) {
            return false
        }

        val chain = LuaCallChainDetector.resolve(identifier) ?: return false
        if (chain.identifiers.firstOrNull() !== identifier) {
            return false
        }

        if (hasVisibleLuaOrSyntheticDeclaration(identifier, context)) {
            return false
        }
        val file = identifier.containingFile as? XMakeFile ?: return false
        if (IdentifierTypeInference.inferType(identifier, context) != null) {
            return false
        }
        return !api.isVisibleModulePath(identifier.text, context, file, identifier)
    }

    private fun hasVisibleLuaOrSyntheticDeclaration(identifier: LuaIdentifier, context: ApiLookupView): Boolean {
        if (LuaIdentifierRoles.isGotoLabelReference(identifier)) {
            return LuaLabelVisibility.resolveLabelReference(identifier) != null
        }
        if (LuaIdentifierRoles.isLabel(identifier)) {
            return true
        }
        return LuaNameVisibilityResolver.resolveLocal(identifier) != null ||
                XMakeVisibleOverlaySymbolResolver.hasSyntheticDeclaration(identifier, context)
    }
}
