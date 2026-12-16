package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.lua.analysis.calls.LuaCallSyntax
import io.xmake.lang.lua.analysis.calls.LuaCallSyntaxAnalyzer
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.description.project.DescriptionModel
import io.xmake.lang.xmake.analysis.lookup.ResolvedApi
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.language.XMakeFile

/** One identifier in one lookup scope, valid for the current read action. */
internal class IdentifierResolution(
    val identifier: LuaIdentifier,
    val context: ApiLookupView,
) {
    val callSyntax = LuaCallSyntaxAnalyzer.classify(identifier)

    /** Conflicting executions have no single target. An unbound name still yields a call for diagnostics. */
    val plainCall: PlainCall? by lazy(LazyThreadSafetyMode.NONE) {
        if (callSyntax != LuaCallSyntax.PlainCall) return@lazy null
        val call = identifier.parent as? LuaFunctionCall ?: return@lazy null
        if (DescriptionModel.isAmbiguousCall(call)) return@lazy null
        PlainCall(VisibleSymbolResolver.resolve(identifier, context))
    }

    val visibleSymbol by lazy(LazyThreadSafetyMode.NONE) {
        when (callSyntax) {
            LuaCallSyntax.PlainCall -> plainCall?.symbol
            is LuaCallSyntax.MemberCall, LuaCallSyntax.Qualifier -> null
            else -> VisibleSymbolResolver.resolve(identifier, context)
        }
    }

    val memberCall by lazy(LazyThreadSafetyMode.NONE) {
        val syntax = callSyntax as? LuaCallSyntax.MemberCall ?: return@lazy null
        QualifiedMemberCall.fromPsi(identifier, syntax, context)
    }

    /** Only API targets have a model. Lua declarations and import bindings live in [visibleSymbol]. */
    fun resolve(): ResolvedApi? {
        memberCall?.let { return it.resolvedApi }
        val symbol = visibleSymbol as? VisibleSymbol.Api ?: return null
        return ResolvedApi(symbol.api)
    }

    fun isUnresolvedCall(): Boolean = memberCall?.isUnresolved() ?: (plainCall?.isUnresolved == true)

    // A builtin function alone cannot supply the root of a module path.
    fun isUnresolvedReceiverRoot(): Boolean =
        identifier.containingFile is XMakeFile && (visibleSymbol == null || visibleSymbol is VisibleSymbol.BuiltinApi)

    class PlainCall(val symbol: VisibleSymbol?) {
        // A restricted API may have no visible binding. Lua and imported bindings take precedence.
        val isApiCandidate get() = symbol == null || symbol is VisibleSymbol.BuiltinApi
        val isUnresolved get() = symbol !is VisibleSymbol.LuaBinding && symbol !is VisibleSymbol.Api
    }
}
