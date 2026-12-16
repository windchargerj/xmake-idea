package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.lua.analysis.calls.LuaCallSyntax
import io.xmake.lang.lua.analysis.calls.LuaCallSyntaxAnalyzer
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.lookup.ResolvedApi
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.language.XMakeFile

internal class IdentifierResolution(
    private val identifier: LuaIdentifier,
    private val context: ApiLookupView
) {
    // One resolver serves one identifier within a read action, including navigation to its declaration.
    val callSyntax by lazy(LazyThreadSafetyMode.NONE) { LuaCallSyntaxAnalyzer.classify(identifier) }

    val visibleSymbol by lazy(LazyThreadSafetyMode.NONE) {
        when (callSyntax) {
            is LuaCallSyntax.MemberCall, LuaCallSyntax.Qualifier -> null
            else -> VisibleSymbolResolver.resolve(identifier, context)
        }
    }

    val memberCall by lazy(LazyThreadSafetyMode.NONE) {
        val syntax = callSyntax as? LuaCallSyntax.MemberCall ?: return@lazy null
        QualifiedMemberCall.fromPsi(identifier, syntax, context)
    }

    fun resolve(): ResolvedApi? {
        memberCall?.let { return it.resolvedApi }
        val symbol = visibleSymbol as? VisibleSymbol.Api ?: return null
        return ResolvedApi(symbol.api)
    }

    fun isUnresolvedCall(): Boolean {
        memberCall?.let { return it.isUnresolved() }
        return callSyntax == LuaCallSyntax.PlainCall && visibleSymbol !is VisibleSymbol.LuaBinding && resolve() == null
    }

    // A builtin function alone cannot supply the root of a module path.
    fun isUnresolvedReceiverRoot(): Boolean =
        identifier.containingFile is XMakeFile && (visibleSymbol == null || visibleSymbol is VisibleSymbol.BuiltinApi)
}
