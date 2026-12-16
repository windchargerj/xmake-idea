package io.xmake.lang.xmake.analysis.inference.hooks


import io.xmake.lang.lua.analysis.calls.LuaCallbackContextResolver
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.scopes.XMakeCallbackRole
import io.xmake.lang.xmake.analysis.scopes.XMakeCallbackRoles
import io.xmake.lang.xmake.analysis.description.ownership.projectScopeKinds
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.script.instances.InstanceType

object VerifiedHookParameterTypeInference {

    /** The instance type of the first parameter of a verified hook callback, read at [identifier]. */
    internal fun resolveVerifiedParameterType(
        identifier: LuaIdentifier,
        api: ProjectApiCatalog
    ): XMakeType? {
        val parameterContext = LuaCallbackContextResolver.resolveParameterContext(identifier) ?: return null
        if (parameterContext.parameterIndex != 0) {
            return null
        }

        val role = XMakeCallbackRoles.of(parameterContext.functionBody, projectScopeKinds(identifier))
            as? XMakeCallbackRole.ScriptHook ?: return null
        if (!XMakeCallbackRoles.isConfirmed(role)) {
            return null
        }
        val scopeKind = role.registrationScopeKind
            ?: LookupContext.at(role.anchor).commonDescriptionApiScopeKind
            ?: return null
        val receiverType = VerifiedHookReceiverTypeResolver.resolveReceiverType(
            scopeKind,
            role.hookName,
            api
        ) ?: return null
        return XMakeType.Instance(InstanceType(receiverType))
    }
}
