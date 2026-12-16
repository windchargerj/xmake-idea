package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.lua.analysis.calls.isDirectGlobalCall
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.calls.InstancePropertyCall
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiOrigin
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull

/** A LuaFunctionCall can contain f(x)(y). Only (x) belongs to the named function. */
internal val LuaArgs.firstInvocation: LuaFunctionCall?
    get() = (parent as? LuaFunctionCall)?.takeIf { it.firstArgumentList === this }

internal sealed interface ArgumentCall {
    val name: String?
    val scopeName: String?

    /** A missing model permits documentation lookup only while the catalog is unavailable. */
    class Named(override val name: String, override val scopeName: String?, val api: ApiModel?) : ArgumentCall

    /** In target:set("kind", ...), the API name is set_kind. It is unknown while typing "kind". */
    class Property(override val scopeName: String, val action: String, override val name: String?) : ArgumentCall

    fun options(runtime: RuntimeArguments?): List<DocumentedParameter> {
        val apiName = name ?: return emptyList()
        if (this is Property && runtime?.hasScopeApi(scopeName, apiName) == false) return emptyList()
        return DocumentedSignatures.optionsFor(apiName, scopeName, runtime?.xmakeVersion)
    }
}

// An unfinished target:set(...) may be attached to on_load. Check the receiver before the call head.
private fun InstancePropertyCall.resolve(args: LuaArgs, view: ApiLookupView): ArgumentCall.Property? {
    val type = MemberReceiverTypeInference.receiverType(receiver, receiver.name, context = view)
    val scope = (type as? XMakeType.Instance)?.instanceType?.value ?: return null
    return ArgumentCall.Property(scope, action, propertyApiName(args))
}

/** Only instance recovery uses the caret's scope. A plain name resolves where the call starts. */
internal fun LuaArgs.resolveArgumentCallForCompletion(receiverView: () -> ApiLookupView): ArgumentCall? {
    InstancePropertyCall.at(this)?.let { return it.resolve(this, receiverView()) }
    val call = firstInvocation ?: return null
    val callee = calledFunction ?: return null
    // A module path requires a direct import even while the call is being typed.
    val eligible = when (callee.name) {
        "import", "inherit", "add_imports" -> call.isDirectGlobalCall()
        else -> call.isXMakeCallCandidate()
    }
    if (!eligible) return null
    return callee.lookupPlainCall(LookupContext.forIdentifier(callee).forCompletion())
}

/** Parameter hints also describe methods and module functions. */
internal fun LuaArgs.resolveArgumentCall(): ArgumentCall? {
    InstancePropertyCall.at(this)?.let { return it.resolve(this, LookupContext.at(it.receiver)) }
    val call = firstInvocation ?: return null
    val callee = calledFunction ?: return null
    if (LuaIdentifierRoles.isMemberName(callee)) {
        val api = call.resolveMemberApi() ?: return null
        return ArgumentCall.Named(callee.name, null, api)
    }
    if (!call.isXMakeCallCandidate()) return null
    return callee.lookupPlainCall(LookupContext.forIdentifier(callee))
}

internal fun LuaArgs.isDirectApiCall(name: String): Boolean {
    val call = firstInvocation ?: return false
    val callee = calledFunction ?: return false
    if (callee.name != name || !call.isDirectGlobalCall()) return false
    return callee.lookupPlainCall(LookupContext.forIdentifier(callee)) != null
}

private fun LuaIdentifier.lookupPlainCall(lookup: ApiLookupView): ArgumentCall.Named? {
    // Conflicting executions have no single call, even when documentation exists.
    val call = IdentifierResolution(this, lookup).plainCall ?: return null
    val scope = lookup.commonDescriptionApiScopeKind?.toDescriptionKeywordOrNull()
    val api = when (val symbol = call.symbol) {
        is VisibleSymbol.Api -> symbol.api.takeUnless { it.origin == ApiOrigin.LUA_SOURCE } ?: return null
        null -> {
            if (project.xmakeAnalysis.catalog.isRuntimeCatalogReady) return null
            if (!lookup.includesEnvironmentBindings && ArgumentRoles.propertyOf(name) != null) return null
            null
        }
        else -> return null
    }
    return ArgumentCall.Named(name, scope, api)
}

/** Argument metadata belongs to the same member as navigation and call classification. */
internal fun LuaFunctionCall.resolveMemberApi(): ApiModel? {
    val function = calledFunction ?: return null
    val context = LookupContext.forIdentifier(function)
    return IdentifierResolution(function, context).memberCall?.resolvedApi?.api
}
