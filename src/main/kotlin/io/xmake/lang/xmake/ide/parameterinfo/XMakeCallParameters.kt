package io.xmake.lang.xmake.ide.parameterinfo

import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.arguments.XMakeApiCallResolution
import io.xmake.lang.xmake.analysis.arguments.XMakeApiParameter
import io.xmake.lang.xmake.analysis.arguments.XMakeApiSignatures
import io.xmake.lang.xmake.analysis.arguments.XMakeArgumentCatalog
import io.xmake.lang.xmake.analysis.calls.InstancePropertyCall
import io.xmake.lang.xmake.analysis.context.PsiApiLookupContext
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.types.XMakeType

/** The function an argument list invokes, named as its API is (`target.set_kind`,
 *  `target:fileconfig`, `io.open`), and the parameters it passes its arguments to. */
internal data class XMakeCalledFunction(val apiName: String, val parameters: List<XMakeApiParameter>)

/** The parameters an API call passes its arguments to. `target:set("kind", v)` is
 *  the call `set_kind(kind, v)` behind the name of the property, and a script API
 *  takes the callback itself, `on_load(script: function (target))`. */
internal object XMakeCallParameters {

    fun of(argumentList: LuaArgs): List<XMakeApiParameter> = resolve(argumentList)?.parameters.orEmpty()

    /** What the argument list invokes; null when its callee is a function of the script, or
     *  an API nothing is known about. */
    fun resolve(argumentList: LuaArgs): XMakeCalledFunction? {
        val call = argumentList.parent as? LuaFunctionCall ?: return null
        InstancePropertyCall.at(argumentList)?.let { return instanceParameters(it, argumentList) }
        val project = argumentList.project
        XMakeApiCallResolution.memberApiCall(call)?.let { api ->
            return XMakeCalledFunction(api.fullName, XMakeApiSignatures.parameters(project, api).orEmpty())
        }
        val apiCall = XMakeApiCallResolution.plainApiCall(call) ?: return null
        val parameters = if (apiCall.api != null) {
            XMakeApiSignatures.parameters(project, apiCall.api).orEmpty()
        } else {
            XMakeApiSignatures.parameters(project, apiCall.name, apiCall.scopeName, null).orEmpty()
        }
        // The API's own name, `target.set_kind`; the bare name only where no catalog answered.
        val apiName = apiCall.api?.fullName ?: apiCall.name
        return XMakeCalledFunction(apiName, parameters)
    }

    private fun instanceParameters(propertyCall: InstancePropertyCall, args: LuaArgs): XMakeCalledFunction? {
        val name = propertyCall.propertyApiName(args) ?: return null
        val receiver = propertyCall.receiver
        val type = MemberReceiverTypeInference.receiverType(
            place = receiver,
            receiverName = receiver.name,
            context = PsiApiLookupContext.at(receiver),
        ) as? XMakeType.Instance ?: return null
        val scope = type.instanceType.value
        val apiType = XMakeArgumentCatalog.surface(args.project)?.scopeApiType(scope, name)
        val parameters = XMakeApiSignatures.parameters(name, scope, apiType) ?: return null
        return XMakeCalledFunction("$scope.$name", listOf(PROPERTY_NAME) + parameters)
    }

    /** xmake defines the method of an instance as `_instance:set(name, ...)`: the first
     *  argument names the property, the ones after it are its values. */
    private val PROPERTY_NAME = XMakeApiParameter("name")
}
