package io.xmake.lang.xmake.analysis.facts

import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.calls.LuaCallSyntaxAnalyzer
import io.xmake.lang.lua.analysis.calls.LuaCallSyntaxKind
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.analysis.calls.isEditorRecoveryCallHead
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.classification.call.CallClassification
import io.xmake.lang.xmake.analysis.classification.call.CallSource
import io.xmake.lang.xmake.analysis.classification.call.CallableClassificationMapping
import io.xmake.lang.xmake.analysis.classification.identifier.LuaHostIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierApiResolver
import io.xmake.lang.xmake.analysis.resolution.identifier.qualifiedMemberCall
import io.xmake.lang.xmake.analysis.resolution.identifier.visibleModuleFunctionSelector
import io.xmake.lang.xmake.analysis.resolution.member.XMakeMemberCallResolver
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.language.XMakeFile

internal object CallClassifier {

    @RequiresReadLock
    fun classify(
        element: LuaIdentifier,
        context: ApiLookupView = LookupContext.forIdentifier(element),
        resolver: IdentifierApiResolver = IdentifierApiResolver(element, context),
    ): CallClassification? {
        val callKind = LuaCallSyntaxAnalyzer.classify(element)
        if (callKind != LuaCallSyntaxKind.None) {
            classifyDirect(element, callKind, context, resolver)?.let { return it }
        }

        return classifyRecovered(element, context, resolver)
    }

    @RequiresReadLock
    fun classifyDirect(
        element: LuaIdentifier,
        callKind: LuaCallSyntaxKind,
        apiContext: ApiLookupView = LookupContext.forIdentifier(element),
        resolver: IdentifierApiResolver = IdentifierApiResolver(element, apiContext),
    ): CallClassification? {
        val file = element.containingFile as? XMakeFile
        val memberResolution = XMakeMemberCallResolver.resolveDirect(element, apiContext, file)
        memberResolution?.classification?.let { return CallClassification(it) }
        if (memberResolution == null && isVisibleModuleFunction(element, apiContext, file)) {
            return CallClassification(XMakeOverlayIdentifierClassification.MODULE_CALL)
        }

        // An unknown obj.set_kind() must never fall through to the global set_kind().
        if (callKind == LuaCallSyntaxKind.MemberCall) return null
        return classifyUnqualified(element, apiContext, resolver.visibleSymbol, CallSource.STABLE_PSI)
    }

    private fun isVisibleModuleFunction(
        element: LuaIdentifier,
        apiContext: ApiLookupView,
        file: XMakeFile?
    ): Boolean {
        val call = element.qualifiedMemberCall(apiContext) ?: return false
        val selector = element.visibleModuleFunctionSelector(call, apiContext) ?: return false
        return XMakeMemberCallResolver.isMemberVisible(element.project.xmakeApi, selector, apiContext, file, element)
    }

    private fun classifyRecovered(
        element: LuaIdentifier,
        apiContext: ApiLookupView,
        resolver: IdentifierApiResolver,
    ): CallClassification? {
        val isCallHead = element.isEditorRecoveryCallHead
        val access = LuaMemberAccessDetector.findIncompleteMemberAccess(element)
        if (access != null) {
            val member = XMakeMemberCallResolver.resolveRecovered(element, access, apiContext) ?: return null
            return member.classification?.let { CallClassification(it, CallSource.EDITOR_RECOVERY) }
        }
        if (!isCallHead) return null
        return classifyUnqualified(element, apiContext, resolver.visibleSymbol, CallSource.EDITOR_RECOVERY)
    }

    private fun classifyUnqualified(
        element: LuaIdentifier,
        apiContext: ApiLookupView,
        symbol: VisibleSymbol?,
        source: CallSource
    ): CallClassification? {
        val name = element.name
        val builtin = when (symbol) {
            is VisibleSymbol.InheritedApi ->
                return CallClassification(CallableClassificationMapping.xmakeOverlayKindForApi(symbol.api), source)

            is VisibleSymbol.ImportedModule -> {
                if (symbol.inferredType !is XMakeType.Function) return null
                return CallClassification(XMakeOverlayIdentifierClassification.FUNCTION_CALL, source)
            }

            is VisibleSymbol.LuaBinding -> {
                if (!LuaIdentifierRoles.isBindableFunctionDeclarationName(symbol.declaration)) return null
                return CallClassification(LuaHostIdentifierClassification.FUNCTION_CALL, source)
            }

            is VisibleSymbol.BuiltinModule -> return null
            is VisibleSymbol.BuiltinApi -> symbol.api
            null -> null
        }

        if (apiContext.anyScope { allowsScopeCalls(it.domain) }) {
            val structuralCall = DescriptionScopeCallClassifier.classify(name, projectScopeKinds(element))
            if (structuralCall != null) {
                return CallClassification(CallableClassificationMapping.structuralKindFor(structuralCall), source)
            }
        }

        return builtin?.let { CallClassification(CallableClassificationMapping.xmakeOverlayKindForApi(it), source) }
    }

    internal fun allowsScopeCalls(currentScope: DomainKind): Boolean =
        currentScope == DomainKind.DESCRIPTION || currentScope == DomainKind.CONFIGURATION
}
