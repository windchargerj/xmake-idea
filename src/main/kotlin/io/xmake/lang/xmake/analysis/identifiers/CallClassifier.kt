package io.xmake.lang.xmake.analysis.identifiers

import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.analysis.calls.LuaCallSyntax
import io.xmake.lang.lua.analysis.calls.LuaMemberAccessDetector
import io.xmake.lang.lua.analysis.calls.isEditorRecoveryCallHead
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.classification.CallClassification
import io.xmake.lang.xmake.analysis.names.classification.CallKinds
import io.xmake.lang.xmake.analysis.names.classification.CallSource
import io.xmake.lang.xmake.analysis.names.classification.IdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.LuaIdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind
import io.xmake.lang.xmake.analysis.resolution.MemberReceiver
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.resolution.identifier.QualifiedMemberCall
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier

internal object CallClassifier {

    @RequiresReadLock
    fun classify(resolution: IdentifierResolution): CallClassification? {
        val kind = when (resolution.callSyntax) {
            LuaCallSyntax.PlainCall -> {
                val call = resolution.plainCall ?: return null
                resolution.unqualifiedKind(call.symbol)
            }
            is LuaCallSyntax.MemberCall -> resolution.memberCall?.kind()
            LuaCallSyntax.ReceiverRoot, LuaCallSyntax.Qualifier -> return null
            LuaCallSyntax.None -> {
                val recovered = resolution.recoveredKind() ?: return null
                return CallClassification(recovered, CallSource.EDITOR_RECOVERY)
            }
        }
        return kind?.let { CallClassification(it) }
    }

    private fun QualifiedMemberCall.kind(): XMakeCallKind? {
        if (resolvedApi == null) return null
        return when (receiver) {
            is MemberReceiver.Module -> XMakeCallKind.MODULE_CALL
            is MemberReceiver.Instance -> XMakeCallKind.INSTANCE_METHOD
            is MemberReceiver.Incompatible, MemberReceiver.Unknown -> null
        }
    }

    private fun IdentifierResolution.recoveredKind(): IdentifierKind? {
        val access = LuaMemberAccessDetector.findIncompleteMemberAccess(identifier)
        if (access != null) return QualifiedMemberCall.recovered(identifier, access, context).kind()
        if (!identifier.isEditorRecoveryCallHead) return null
        return unqualifiedKind(visibleSymbol)
    }

    private fun IdentifierResolution.unqualifiedKind(symbol: VisibleSymbol?): IdentifierKind? {
        // Lua bindings and imports can replace even a scope entry such as target().
        val builtin = when (symbol) {
            is VisibleSymbol.InheritedApi -> return CallKinds.forApi(symbol.api)
            is VisibleSymbol.ImportedModule ->
                return XMakeCallKind.FUNCTION_CALL.takeIf { symbol.inferredType is XMakeType.Function }
            is VisibleSymbol.LuaBinding -> {
                if (!LuaIdentifierRoles.isBindableFunctionDeclarationName(symbol.declaration)) return null
                return LuaIdentifierKind.FUNCTION_CALL
            }
            is VisibleSymbol.BuiltinModule -> return null
            is VisibleSymbol.BuiltinApi -> symbol.api
            null -> null
        }

        if (context.includesEnvironmentBindings) {
            val scope = DescriptionScopeCallClassifier.classify(identifier.name, projectScopeKinds(identifier))
            if (scope != null) return CallKinds.forScope(scope)
        }
        return builtin?.let(CallKinds::forApi)
    }
}
