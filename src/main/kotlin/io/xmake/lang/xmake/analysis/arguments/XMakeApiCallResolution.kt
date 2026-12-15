package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.calls.PsiPlainXMakeCallEligibility
import io.xmake.lang.xmake.analysis.context.PsiApiLookupContext
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.ApiResolutionResult
import io.xmake.lang.xmake.analysis.resolution.identifier.qualifiedApiSelector
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.description.scope.toDescriptionKeywordOrNull
import io.xmake.lang.xmake.language.XMakeFile

/** Which API a call invokes, judged for the argument metadata that answers it. */
internal object XMakeApiCallResolution {

    data class PlainApiCall(val name: String, val scopeName: String?, val api: ApiModel?)

    /** A plain call that can use API argument metadata. Without a runtime answer, docs may help. */
    fun plainApiCall(call: LuaFunctionCall): PlainApiCall? {
        val callee = call.calledFunction ?: return null
        if (PsiPlainXMakeCallEligibility.isProvenNonPlainOrShadowedCall(call)) return null
        val context = PsiApiLookupContext.forIdentifier(callee)
        val semantics = call.project.xmakeApi
        val api = semantics.findUnqualifiedApi(
            name = callee.name,
            context = context,
            file = call.containingFile as? XMakeFile,
            place = callee,
        )
        if (api == null && semantics.isRuntimeCatalogReady) return null
        return PlainApiCall(callee.name, context.descriptionScopeType?.toDescriptionKeywordOrNull(), api)
    }

    /** The API a call written with a receiver invokes: the instance method of
     *  `target:fileconfig(...)`, the function of a module in `io.open(...)`. Null for a call
     *  without a receiver, and for a receiver that is no instance or module the project knows. */
    fun memberApiCall(call: LuaFunctionCall): ApiModel? {
        val function = call.calledFunction ?: return null
        val context = PsiApiLookupContext.forIdentifier(function)
        val selector = function.qualifiedApiSelector(context) ?: return null
        return when (val resolution = call.project.xmakeApi.resolveQualifiedSelector(selector, context)) {
            is ApiResolutionResult.Resolved -> resolution.api
            is ApiResolutionResult.NotFound -> null
        }
    }
}
