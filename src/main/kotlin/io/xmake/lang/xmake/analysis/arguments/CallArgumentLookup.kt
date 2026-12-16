package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.calls.InstancePropertyCall
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.resolution.identifier.IdentifierResolution
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import io.xmake.lang.xmake.language.XMakeFile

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
    unknownCallersFallback: ApiLookupView? = null,
): UnqualifiedCall? {
    val callee = calledFunction ?: return null
    if (!isXMakeCallCandidate()) return null
    val lookup = when (val context = LookupContext.forIdentifier(callee)) {
        is ApiLookupView.UnknownCallers -> unknownCallersFallback ?: context
        else -> context
    }
    val scopeName = lookup.commonDescriptionApiScopeKind?.toDescriptionKeywordOrNull()
    val analysis = project.xmakeAnalysis
    val api = analysis.names.findUnqualifiedApi(
        name = callee.name,
        context = lookup,
        file = containingFile as? XMakeFile,
        place = callee,
    )
    return when {
        api != null -> UnqualifiedCall.Resolved(callee.name, scopeName, api)
        analysis.catalog.isRuntimeCatalogReady -> null
        else -> UnqualifiedCall.DocumentationOnly(callee.name, scopeName)
    }
}

/** An accessor spelling alone does not establish the property scope. */
internal fun InstancePropertyCall.instanceScopeName(context: ApiLookupView = LookupContext.at(receiver)): String? {
    val type = MemberReceiverTypeInference.receiverType(receiver, receiver.name, context = context)
    return (type as? XMakeType.Instance)?.instanceType?.value
}

/** Instance methods and module functions require a resolved selector. */
internal fun LuaFunctionCall.resolveMemberApi(): ApiModel? {
    val function = calledFunction ?: return null
    val context = LookupContext.forIdentifier(function)
    val selector = IdentifierResolution(function, context).qualifiedApiSelector() ?: return null
    return when (val resolution = project.xmakeAnalysis.catalog.resolveQualifiedSelector(selector, context)) {
        is ApiResolutionResult.Resolved -> resolution.api
        is ApiResolutionResult.NotFound -> null
    }
}
