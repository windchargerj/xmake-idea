package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.calls.isXMakeCallCandidate
import io.xmake.lang.xmake.analysis.context.LookupContext
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.lookup.ApiResolutionResult
import io.xmake.lang.xmake.analysis.resolution.identifier.qualifiedApiSelector
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import io.xmake.lang.xmake.language.XMakeFile

/** Resolves calls for argument hints and completion. */
internal object XMakeApiCallResolution {

    data class PlainApiCall(val name: String, val scopeName: String?, val api: ApiModel?)

    /** A plain call that can use API argument metadata. Without a runtime answer, docs may help. */
    fun plainApiCall(call: LuaFunctionCall): PlainApiCall? {
        val callee = call.calledFunction ?: return null
        if (!call.isXMakeCallCandidate()) return null
        val context = LookupContext.forIdentifier(callee)
        val semantics = call.project.xmakeApi
        val api = semantics.findUnqualifiedApi(
            name = callee.name,
            context = context,
            file = call.containingFile as? XMakeFile,
            place = callee,
        )
        if (api == null && semantics.isRuntimeCatalogReady) return null

        // Scripts and unknown domains have no implicit target scope for `add_deps`.
        val scopeName = context.descriptionApiScopeKind?.toDescriptionKeywordOrNull()
        return PlainApiCall(callee.name, scopeName, api)
    }

    /** Handles both instance methods (`target:fileconfig`) and module functions (`io.open`). */
    fun memberApiCall(call: LuaFunctionCall): ApiModel? {
        val function = call.calledFunction ?: return null
        val context = LookupContext.forIdentifier(function)
        val selector = function.qualifiedApiSelector(context) ?: return null
        return when (val resolution = call.project.xmakeApi.resolveQualifiedSelector(selector, context)) {
            is ApiResolutionResult.Resolved -> resolution.api
            is ApiResolutionResult.NotFound -> null
        }
    }
}
