package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.calls.InstancePropertyCall
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.identifier.qualifiedApiSelector
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import io.xmake.lang.xmake.language.XMakeFile

/** Parser recovery can leave the callee uncertain. A name alone only supports a documentation lookup. */
internal sealed interface UnqualifiedCallCandidate {
    val name: String
    val scopeName: String?

    data class ApiMatch(
        override val name: String,
        override val scopeName: String?,
        val api: ApiModel,
    ) : UnqualifiedCallCandidate

    data class DocumentationFallback(
        override val name: String,
        override val scopeName: String?,
    ) : UnqualifiedCallCandidate
}

internal fun LuaFunctionCall.unqualifiedCallCandidate(
    unknownCallersFallback: ApiLookupView? = null,
): UnqualifiedCallCandidate? {
    val callee = calledFunction ?: return null
    if (!isXMakeCallCandidate()) return null
    val lookup = when (val context = LookupContext.forIdentifier(callee)) {
        is ApiLookupView.UnknownCallers -> unknownCallersFallback ?: context
        else -> context
    }
    val scopeName = lookup.commonDescriptionApiScopeKind?.toDescriptionKeywordOrNull()
    val semantics = project.xmakeApi
    val api = semantics.findUnqualifiedApi(
        name = callee.name,
        context = lookup,
        file = containingFile as? XMakeFile,
        place = callee,
    )
    return when {
        api != null -> UnqualifiedCallCandidate.ApiMatch(callee.name, scopeName, api)
        semantics.isRuntimeCatalogReady -> null
        else -> UnqualifiedCallCandidate.DocumentationFallback(callee.name, scopeName)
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
    val selector = function.qualifiedApiSelector(context) ?: return null
    return when (val resolution = project.xmakeApi.resolveQualifiedSelector(selector, context)) {
        is ApiResolutionResult.Resolved -> resolution.api
        is ApiResolutionResult.NotFound -> null
    }
}
