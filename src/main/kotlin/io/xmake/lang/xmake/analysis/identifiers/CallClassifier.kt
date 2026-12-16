package io.xmake.lang.xmake.analysis.identifiers

import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.calls.LuaCallSyntaxAnalyzer
import io.xmake.lang.lua.analysis.calls.LuaCallSyntaxKind
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.analysis.calls.isEditorRecoveryCallHead
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.classification.CallClassification
import io.xmake.lang.xmake.analysis.names.classification.CallKinds
import io.xmake.lang.xmake.analysis.names.classification.CallSource
import io.xmake.lang.xmake.analysis.names.classification.LuaIdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.resolution.identifier.QualifiedMemberCall
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier

internal object CallClassifier {

    @RequiresReadLock
    fun classify(
        element: LuaIdentifier,
        context: ApiLookupView = LookupContext.forIdentifier(element),
        resolver: IdentifierResolution = IdentifierResolution(element, context),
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
        resolver: IdentifierResolution = IdentifierResolution(element, apiContext),
    ): CallClassification? {
        // An unknown obj.set_kind() must never fall through to the global set_kind().
        if (callKind == LuaCallSyntaxKind.MemberCall) {
            return resolver.memberCall?.classification(CallSource.STABLE_PSI)
        }
        return classifyUnqualified(element, apiContext, resolver.visibleSymbol, CallSource.STABLE_PSI)
    }

    private fun QualifiedMemberCall.classification(source: CallSource): CallClassification? {
        if (resolvedApi == null) return null
        val kind = when (receiver) {
            is MemberReceiver.Module -> XMakeCallKind.MODULE_CALL
            is MemberReceiver.Instance -> XMakeCallKind.INSTANCE_METHOD
            is MemberReceiver.Incompatible, MemberReceiver.Unknown -> return null
        }
        return CallClassification(kind, source)
    }

    private fun classifyRecovered(
        element: LuaIdentifier,
        apiContext: ApiLookupView,
        resolver: IdentifierResolution,
    ): CallClassification? {
        val isCallHead = element.isEditorRecoveryCallHead
        val access = LuaMemberAccessDetector.findIncompleteMemberAccess(element)
        if (access != null) {
            return QualifiedMemberCall.recovered(element, access, apiContext).classification(CallSource.EDITOR_RECOVERY)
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
                return CallClassification(CallKinds.forApi(symbol.api), source)

            is VisibleSymbol.ImportedModule -> {
                if (symbol.inferredType !is XMakeType.Function) return null
                return CallClassification(XMakeCallKind.FUNCTION_CALL, source)
            }

            is VisibleSymbol.LuaBinding -> {
                if (!LuaIdentifierRoles.isBindableFunctionDeclarationName(symbol.declaration)) return null
                return CallClassification(LuaIdentifierKind.FUNCTION_CALL, source)
            }

            is VisibleSymbol.BuiltinModule -> return null
            is VisibleSymbol.BuiltinApi -> symbol.api
            null -> null
        }

        if (apiContext.anyScope { allowsScopeCalls(it.domain) }) {
            val structuralCall = DescriptionScopeCallClassifier.classify(name, projectScopeKinds(element))
            if (structuralCall != null) {
                return CallClassification(CallKinds.forScope(structuralCall), source)
            }
        }

        return builtin?.let { CallClassification(CallKinds.forApi(it), source) }
    }

    internal fun allowsScopeCalls(currentScope: DomainKind): Boolean =
        currentScope == DomainKind.DESCRIPTION || currentScope == DomainKind.CONFIGURATION
}
