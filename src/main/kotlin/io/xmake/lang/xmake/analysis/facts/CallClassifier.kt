package io.xmake.lang.xmake.analysis.facts

import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.LuaNameVisibility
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
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.identifier.qualifiedMemberCall
import io.xmake.lang.xmake.analysis.resolution.identifier.visibleModuleFunctionSelector
import io.xmake.lang.xmake.analysis.resolution.member.XMakeMemberCallResolver
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.symbol.visible.resolution.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.language.XMakeFile

internal object CallClassifier {

    @RequiresReadLock
    fun classify(
        element: LuaIdentifier,
        context: ApiLookupView = LookupContext.forIdentifier(element)
    ): CallClassification? {
        val callKind = LuaCallSyntaxAnalyzer.classify(element)
        if (callKind == LuaCallSyntaxKind.PlainCall && hasLuaFunctionBinding(element, context)) {
            return CallClassification(kind = LuaHostIdentifierClassification.FUNCTION_CALL)
        }
        if (callKind != LuaCallSyntaxKind.None) {
            classifyDirect(element, callKind, context)?.let { return it }
        }

        if (hasLuaFunctionBinding(element, context) && element.isEditorRecoveryCallHead) {
            return CallClassification(
                kind = LuaHostIdentifierClassification.FUNCTION_CALL,
                source = CallSource.EDITOR_RECOVERY
            )
        }

        return classifyRecovered(element, context)
    }

    private fun hasLuaFunctionBinding(element: LuaIdentifier, context: ApiLookupView): Boolean {
        val binding = LuaNameVisibility.resolveBinding(
            element,
            includeEnvironment = context.includesEnvironmentBindings,
        )
        return binding != null && LuaIdentifierRoles.isBindableFunctionDeclarationName(binding)
    }

    @RequiresReadLock
    fun classifyDirect(
        element: LuaIdentifier,
        callKind: LuaCallSyntaxKind,
        apiContext: ApiLookupView = LookupContext.forIdentifier(element)
    ): CallClassification? {
        val file = element.containingFile as? XMakeFile
        val memberResolution = XMakeMemberCallResolver.resolveDirect(element, apiContext, file)
        memberResolution?.classification?.let { return CallClassification(it) }
        if (memberResolution == null && isVisibleModuleFunction(element, apiContext, file)) {
            return CallClassification(XMakeOverlayIdentifierClassification.MODULE_CALL)
        }

        // An unknown obj.set_kind() must never fall through to the global set_kind().
        if (callKind == LuaCallSyntaxKind.MemberCall) return null
        return classifyUnqualified(element, apiContext, CallSource.STABLE_PSI)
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
        apiContext: ApiLookupView
    ): CallClassification? {
        val access = LuaMemberAccessDetector.findIncompleteMemberAccess(element)
        if (access == null) {
            if (!element.isEditorRecoveryCallHead) return null
            return classifyUnqualified(element, apiContext, CallSource.EDITOR_RECOVERY)
        }

        val member = XMakeMemberCallResolver.resolveRecovered(element, access, apiContext) ?: return null
        return member.classification?.let { CallClassification(it, CallSource.EDITOR_RECOVERY) }
    }

    private fun classifyUnqualified(
        element: LuaIdentifier,
        apiContext: ApiLookupView,
        source: CallSource
    ): CallClassification? {
        val api = element.project.xmakeApi
        val name = element.name
        when (val symbol = VisibleSymbolResolver.resolve(element, apiContext)) {
            is VisibleSymbol.InheritedApi ->
                return CallClassification(CallableClassificationMapping.xmakeOverlayKindForApi(symbol.api), source)

            is VisibleSymbol.ImportedModule -> {
                if (symbol.inferredType !is XMakeType.Function) return null
                return CallClassification(XMakeOverlayIdentifierClassification.FUNCTION_CALL, source)
            }

            is VisibleSymbol.Local, is VisibleSymbol.BuiltinModule -> return null
            is VisibleSymbol.BuiltinApi, null -> Unit
        }

        if (allowsScopeCalls(apiContext.domain)) {
            val structuralCall = DescriptionScopeCallClassifier.classify(name, api.projectScopeKinds)
            if (structuralCall != null) {
                return CallClassification(CallableClassificationMapping.structuralKindFor(structuralCall), source)
            }
        }

        val file = element.containingFile as? XMakeFile
        val model = api.findUnqualifiedApi(name, apiContext, file, element) ?: return null
        return CallClassification(CallableClassificationMapping.xmakeOverlayKindForApi(model), source)
    }

    internal fun allowsScopeCalls(currentScope: DomainKind): Boolean =
        currentScope == DomainKind.DESCRIPTION || currentScope == DomainKind.CONFIGURATION
}
