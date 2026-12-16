package io.xmake.lang.xmake.analysis.names.classification

import io.xmake.lang.xmake.analysis.lookup.CrossDomainVisibleInterfaces
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall

internal enum class ScopeCallKind : IdentifierKind {
    CONFIGURATION_DOMAIN_ENTRY,
    CONFIGURATION_DOMAIN_END,
    NAMESPACE_ENTRY,
    NAMESPACE_END;

    override val isReferenceCandidate: Boolean get() = true
}

internal enum class XMakeCallKind : IdentifierKind {
    FUNCTION_CALL,
    DESCRIPTION_BUILTIN_FUNCTION_CALL,
    SCRIPT_BUILTIN_FUNCTION_CALL,
    DESCRIPTION_API_CALL,
    SCRIPT_API_CALL,
    MODULE_CALL,
    INSTANCE_METHOD;

    override val isReferenceCandidate: Boolean get() = true
}

internal object CallKinds {
    fun forScope(call: DescriptionScopeCall): ScopeCallKind =
        when (call) {
            is DescriptionScopeCall.ConfigurationEntry ->
                ScopeCallKind.CONFIGURATION_DOMAIN_ENTRY

            is DescriptionScopeCall.ConfigurationEnd ->
                ScopeCallKind.CONFIGURATION_DOMAIN_END

            DescriptionScopeCall.NamespaceEntry -> ScopeCallKind.NAMESPACE_ENTRY
            DescriptionScopeCall.NamespaceEnd -> ScopeCallKind.NAMESPACE_END
        }

    fun forApi(api: ApiModel): XMakeCallKind =
        when (api.type) {
            is ApiType.ScriptApi.TopLevelApi -> XMakeCallKind.SCRIPT_BUILTIN_FUNCTION_CALL
            is ApiType.ScriptApi -> XMakeCallKind.SCRIPT_API_CALL
            is ApiType.DescriptionApi.GlobalInterface ->
                if (CrossDomainVisibleInterfaces.isBuiltinFunctionInterface(api.registration)) {
                    XMakeCallKind.DESCRIPTION_BUILTIN_FUNCTION_CALL
                } else {
                    XMakeCallKind.DESCRIPTION_API_CALL
                }

            else -> XMakeCallKind.DESCRIPTION_API_CALL
        }
}
