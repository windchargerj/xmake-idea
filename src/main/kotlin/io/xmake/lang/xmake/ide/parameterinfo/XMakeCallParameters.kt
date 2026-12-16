package io.xmake.lang.xmake.ide.parameterinfo

import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.arguments.UnqualifiedCallCandidate
import io.xmake.lang.xmake.analysis.arguments.XMakeApiParameter
import io.xmake.lang.xmake.analysis.arguments.XMakeApiSignatures
import io.xmake.lang.xmake.analysis.arguments.XMakeArgumentCatalog
import io.xmake.lang.xmake.analysis.arguments.instanceScopeName
import io.xmake.lang.xmake.analysis.arguments.resolveMemberApi
import io.xmake.lang.xmake.analysis.arguments.unqualifiedCallCandidate
import io.xmake.lang.xmake.analysis.calls.InstancePropertyCall
import io.xmake.lang.xmake.catalog.api.ApiModel

/** The name and parameters to present. A documentation fallback keeps the name as written. */
internal data class CallSignature(
    val name: String,
    val parameters: List<XMakeApiParameter>,
    val firstValueIndex: Int = 0,
)

internal object XMakeCallParameters {

    fun of(argumentList: LuaArgs): List<XMakeApiParameter> = resolve(argumentList)?.parameters.orEmpty()

    fun resolve(argumentList: LuaArgs): CallSignature? {
        val call = argumentList.parent as? LuaFunctionCall ?: return null
        InstancePropertyCall.at(argumentList)?.let { return instanceParameters(it, argumentList) }

        fun signature(api: ApiModel): CallSignature? =
            XMakeApiSignatures.parameters(call.project, api)?.let { CallSignature(api.fullName, it) }

        call.resolveMemberApi()?.let { return signature(it) }
        return when (val candidate = call.unqualifiedCallCandidate()) {
            is UnqualifiedCallCandidate.ApiMatch -> signature(candidate.api)
            is UnqualifiedCallCandidate.DocumentationFallback ->
                XMakeApiSignatures.documentedParameters(candidate.name, candidate.scopeName)
                    ?.let { CallSignature(candidate.name, it) }
            null -> null
        }
    }

    private fun instanceParameters(propertyCall: InstancePropertyCall, args: LuaArgs): CallSignature? {
        val name = propertyCall.propertyApiName(args) ?: return null
        val scope = propertyCall.instanceScopeName() ?: return null
        val apiType = XMakeArgumentCatalog.surface(args.project)?.scopeApiType(scope, name)
        val parameters = XMakeApiSignatures.parameters(name, scope, apiType) ?: return null
        return CallSignature("$scope.$name", listOf(PROPERTY_NAME) + parameters, firstValueIndex = 1)
    }

    /** xmake defines the method of an instance as `_instance:set(name, ...)`: the first
     *  argument names the property, the ones after it are its values. */
    private val PROPERTY_NAME = XMakeApiParameter("name")
}
