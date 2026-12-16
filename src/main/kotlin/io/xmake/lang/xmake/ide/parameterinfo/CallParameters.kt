package io.xmake.lang.xmake.ide.parameterinfo

import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.arguments.ApiParameter
import io.xmake.lang.xmake.analysis.arguments.ApiSignatures
import io.xmake.lang.xmake.analysis.arguments.ArgumentCatalog
import io.xmake.lang.xmake.analysis.arguments.UnqualifiedCall
import io.xmake.lang.xmake.analysis.arguments.instanceScopeName
import io.xmake.lang.xmake.analysis.arguments.lookupUnqualifiedCall
import io.xmake.lang.xmake.analysis.arguments.resolveMemberApi
import io.xmake.lang.xmake.analysis.calls.InstancePropertyCall
import io.xmake.lang.xmake.catalog.api.ApiModel

/** The name and parameters to present. A documentation fallback keeps the name as written. */
internal data class CallSignature(
    val name: String,
    val parameters: List<ApiParameter>,
    val firstValueIndex: Int = 0,
)

internal object CallParameters {

    fun of(argumentList: LuaArgs): List<ApiParameter> = resolve(argumentList)?.parameters.orEmpty()

    fun resolve(argumentList: LuaArgs): CallSignature? {
        val call = argumentList.parent as? LuaFunctionCall ?: return null
        // Recovery can attach an unfinished target:set(...) to the enclosing callback.
        // Its own receiver still identifies the property independently of the call head.
        InstancePropertyCall.at(argumentList)?.let { return instanceParameters(it, argumentList) }
        if (argumentList !== call.firstArgumentList) return null

        fun signature(api: ApiModel): CallSignature? =
            ApiSignatures.parameters(call.project, api)?.let { CallSignature(api.fullName, it) }

        val callee = call.calledFunction ?: return null
        if (LuaIdentifierRoles.isMemberName(callee)) return call.resolveMemberApi()?.let(::signature)
        return when (val candidate = call.lookupUnqualifiedCall()) {
            is UnqualifiedCall.Resolved -> signature(candidate.api)
            is UnqualifiedCall.DocumentationOnly ->
                ApiSignatures.documentedParameters(candidate.name, candidate.scopeName)
                    ?.let { CallSignature(candidate.name, it) }
            null -> null
        }
    }

    private fun instanceParameters(propertyCall: InstancePropertyCall, args: LuaArgs): CallSignature? {
        val name = propertyCall.propertyApiName(args) ?: return null
        val scope = propertyCall.instanceScopeName() ?: return null
        val apiType = ArgumentCatalog.runtimeArguments(args.project)?.scopeApiType(scope, name)
        val parameters = ApiSignatures.parameters(name, scope, apiType) ?: return null
        return CallSignature("$scope.$name", listOf(PROPERTY_NAME) + parameters, firstValueIndex = 1)
    }

    // In target:set(name, ...), the property name precedes the API arguments.
    private val PROPERTY_NAME = ApiParameter("name")
}
