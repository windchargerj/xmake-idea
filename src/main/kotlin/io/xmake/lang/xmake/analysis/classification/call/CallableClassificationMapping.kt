package io.xmake.lang.xmake.analysis.classification.call

import io.xmake.lang.xmake.analysis.classification.identifier.StructuralIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification
import io.xmake.lang.xmake.analysis.context.CrossDomainVisibleInterfaces
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall

internal object CallableClassificationMapping {
    fun structuralKindFor(call: DescriptionScopeCall): StructuralIdentifierClassification =
        when (call) {
            is DescriptionScopeCall.ConfigurationEntry ->
                StructuralIdentifierClassification.CONFIGURATION_DOMAIN_ENTRY

            is DescriptionScopeCall.ConfigurationEnd ->
                StructuralIdentifierClassification.CONFIGURATION_DOMAIN_END

            DescriptionScopeCall.NamespaceEntry -> StructuralIdentifierClassification.NAMESPACE_ENTRY
            DescriptionScopeCall.NamespaceEnd -> StructuralIdentifierClassification.NAMESPACE_END
        }

    fun xmakeOverlayKindForApi(api: ApiModel): XMakeOverlayIdentifierClassification =
        when (api.type) {
            is ApiType.ScriptApi.TopLevelApi -> XMakeOverlayIdentifierClassification.SCRIPT_BUILTIN_FUNCTION_CALL
            is ApiType.ScriptApi -> XMakeOverlayIdentifierClassification.SCRIPT_API_CALL
            is ApiType.DescriptionApi.GlobalInterface ->
                if (CrossDomainVisibleInterfaces.isBuiltinFunctionInterface(api.registration)) {
                    XMakeOverlayIdentifierClassification.DESCRIPTION_BUILTIN_FUNCTION_CALL
                } else {
                    XMakeOverlayIdentifierClassification.DESCRIPTION_API_CALL
                }

            else -> XMakeOverlayIdentifierClassification.DESCRIPTION_API_CALL
        }

}
