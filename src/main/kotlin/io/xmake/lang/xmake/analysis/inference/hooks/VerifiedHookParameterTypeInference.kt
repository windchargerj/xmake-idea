package io.xmake.lang.xmake.analysis.inference.hooks

import io.xmake.lang.lua.analysis.calls.LuaCallbackContextResolver
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.script.instances.InstanceType

object VerifiedHookParameterTypeInference {

    /** The instance type of the first parameter of a verified hook callback, read at [identifier]. */
    internal fun resolveVerifiedParameterType(
        identifier: LuaIdentifier,
        api: XMakeProjectSemantics
    ): XMakeType? {
        val parameterContext = LuaCallbackContextResolver.resolveParameterContext(identifier) ?: return null
        if (parameterContext.parameterIndex != 0) {
            return null
        }

        val hookContext = LuaCallbackContextResolver.resolveCallContext(parameterContext.functionBody) ?: return null
        val receiverType = VerifiedHookReceiverTypeResolver.resolveReceiverType(
            hookContext.anchor,
            hookContext.calleeName,
            api
        ) ?: return null
        return XMakeType.Instance(InstanceType(receiverType))
    }
}
