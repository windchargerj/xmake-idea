package io.xmake.lang.xmake.ide.parameterinfo

import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.xmake.analysis.arguments.ApiParameter
import io.xmake.lang.xmake.analysis.arguments.ApiSignatures
import io.xmake.lang.xmake.analysis.arguments.ArgumentCall
import io.xmake.lang.xmake.analysis.arguments.ArgumentCatalog
import io.xmake.lang.xmake.analysis.arguments.resolveArgumentCall

/** The name and parameters to present. A documentation fallback keeps the name as written. */
internal data class CallSignature(
    val name: String,
    val parameters: List<ApiParameter>,
    val firstValueIndex: Int = 0,
)

internal object CallParameters {

    fun of(argumentList: LuaArgs): List<ApiParameter> = resolve(argumentList)?.parameters.orEmpty()

    fun resolve(argumentList: LuaArgs): CallSignature? {
        val call = argumentList.resolveArgumentCall() ?: return null
        val name = call.name ?: return null
        return when (call) {
            is ArgumentCall.Named -> {
                val api = call.api
                if (api != null) {
                    ApiSignatures.parameters(argumentList.project, api)?.let { CallSignature(api.fullName, it) }
                } else {
                    ApiSignatures.documentedParameters(name, call.scopeName)?.let { CallSignature(name, it) }
                }
            }
            is ArgumentCall.Property -> {
                val scope = call.scopeName
                val apiType = ArgumentCatalog.runtimeArguments(argumentList.project)?.scopeApiType(scope, name)
                val parameters = ApiSignatures.parameters(name, scope, apiType) ?: return null
                CallSignature("$scope.$name", listOf(PROPERTY_NAME) + parameters, firstValueIndex = 1)
            }
        }
    }

    // In target:set(name, ...), the property name precedes the API arguments.
    private val PROPERTY_NAME = ApiParameter("name")
}
