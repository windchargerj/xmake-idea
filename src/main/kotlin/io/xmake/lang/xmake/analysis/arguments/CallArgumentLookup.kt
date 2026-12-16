package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.lua.analysis.calls.isDirectGlobalCall
import io.xmake.lang.lua.psi.LuaFunctionCall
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

/** Only allow a name-only lookup while the runtime catalog is unavailable. */
internal sealed interface UnqualifiedCall {
    val name: String
    val scopeName: String?

    data class Resolved(
        override val name: String,
        override val scopeName: String?,
        val api: ApiModel,
    ) : UnqualifiedCall

    data class DocumentationOnly(
        override val name: String,
        override val scopeName: String?,
    ) : UnqualifiedCall
}

internal fun LuaFunctionCall.lookupUnqualifiedCall(
    forCompletion: Boolean = false,
    requireDirectCall: Boolean = false,
): UnqualifiedCall? {
    val callee = calledFunction ?: return null
    val eligible = if (requireDirectCall) isDirectGlobalCall() else isXMakeCallCandidate()
    if (!eligible) return null

    val context = LookupContext.forIdentifier(callee)
    val lookup = if (forCompletion) context.forCompletion() else context
    // Only a consistent call with a missing symbol can fall back to documentation.
    val call = IdentifierResolution(callee, lookup).plainCall ?: return null
    val scopeName = lookup.commonDescriptionApiScopeKind?.toDescriptionKeywordOrNull()
    return when (val symbol = call.symbol) {
        is VisibleSymbol.Api -> {
            if (symbol.api.origin == ApiOrigin.LUA_SOURCE) return null
            UnqualifiedCall.Resolved(callee.name, scopeName, symbol.api)
        }
        null -> {
            if (project.xmakeAnalysis.catalog.isRuntimeCatalogReady) return null
            // The documentation snapshot also lists configuration properties by their bare names.
            if (!lookup.includesEnvironmentBindings && ArgumentRoles.propertyOf(callee.name) != null) return null
            UnqualifiedCall.DocumentationOnly(callee.name, scopeName)
        }
        else -> null
    }
}

/** An accessor spelling alone does not establish the property scope. */
internal fun InstancePropertyCall.instanceScopeName(context: ApiLookupView = LookupContext.at(receiver)): String? {
    val type = MemberReceiverTypeInference.receiverType(receiver, receiver.name, context = context)
    return (type as? XMakeType.Instance)?.instanceType?.value
}

/** Argument metadata belongs to the same member as navigation and call classification. */
internal fun LuaFunctionCall.resolveMemberApi(): ApiModel? {
    val function = calledFunction ?: return null
    val context = LookupContext.forIdentifier(function)
    return IdentifierResolution(function, context).memberCall?.resolvedApi?.api
}
