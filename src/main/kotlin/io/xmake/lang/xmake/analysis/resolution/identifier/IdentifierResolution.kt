package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.lua.analysis.calls.LuaCallSyntax
import io.xmake.lang.lua.analysis.calls.LuaCallSyntaxAnalyzer
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.lookup.ResolvedApi
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.language.XMakeFile

internal class IdentifierResolution(
    private val identifier: LuaIdentifier,
    private val context: ApiLookupView
) {
    private val modules = identifier.project.xmakeAnalysis.modules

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

    val isNestedCallQualifier: Boolean
        get() = callSyntax == LuaCallSyntax.ReceiverRoot || callSyntax == LuaCallSyntax.Qualifier

    fun resolve(): ResolvedApi? {
        memberCall?.let { return it.resolvedApi }
        val symbol = visibleSymbol as? VisibleSymbol.Api ?: return null
        return ResolvedApi(symbol.api)
    }

    fun isUnresolvedCall(): Boolean {
        memberCall?.let { return it.isUnresolved() }
        return callSyntax == LuaCallSyntax.PlainCall && visibleSymbol !is VisibleSymbol.LuaBinding && resolve() == null
    }

    fun isUnresolvedNestedQualifier(): Boolean {
        // Only the root of a.b.c() is a variable reference.
        if (callSyntax != LuaCallSyntax.ReceiverRoot) return false
        if (hasVisibleLuaOrSyntheticDeclaration()) return false
        val file = identifier.containingFile as? XMakeFile ?: return false
        if (IdentifierTypeInference.inferType(identifier, context) != null) return false
        return !modules.isVisiblePath(identifier.text, context, file, identifier)
    }

    private fun hasVisibleLuaOrSyntheticDeclaration(): Boolean = when (visibleSymbol) {
        is VisibleSymbol.LuaBinding, is VisibleSymbol.ImportedModule, is VisibleSymbol.InheritedApi -> true
        else -> false
    }
}
