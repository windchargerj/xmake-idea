package io.xmake.lang.xmake.analysis.classification.call

import io.xmake.lang.xmake.analysis.classification.identifier.StructuralIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.DescriptionApiRegistration
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class CallableClassificationMappingTest : TestCase() {

    fun testStructuralScopeCallsKeepTheirExistingClassification() {
        assertEquals(
            StructuralIdentifierClassification.CONFIGURATION_DOMAIN_ENTRY,
            CallableClassificationMapping.structuralKindFor(
                DescriptionScopeCall.ConfigurationEntry(ConfigurationDomainType.TARGET)
            )
        )
        assertEquals(
            StructuralIdentifierClassification.CONFIGURATION_DOMAIN_END,
            CallableClassificationMapping.structuralKindFor(
                DescriptionScopeCall.ConfigurationEnd(ConfigurationDomainType.TARGET)
            )
        )
        assertEquals(
            StructuralIdentifierClassification.NAMESPACE_ENTRY,
            CallableClassificationMapping.structuralKindFor(DescriptionScopeCall.NamespaceEntry)
        )
        assertEquals(
            StructuralIdentifierClassification.NAMESPACE_END,
            CallableClassificationMapping.structuralKindFor(DescriptionScopeCall.NamespaceEnd)
        )
    }

    fun testApiTypesKeepTheirExistingOverlayClassification() {
        val scriptApiTypes = listOf(
            ApiType.ScriptApi.BuiltinModuleApi(ModulePath("core.base")),
            ApiType.ScriptApi.ExtensionModuleApi(ModulePath("core.tools")),
            ApiType.ScriptApi.InstanceApi(InstanceType("target"))
        )
        assertEquals(
            XMakeOverlayIdentifierClassification.SCRIPT_BUILTIN_FUNCTION_CALL,
            CallableClassificationMapping.xmakeOverlayKindForApi(api("script", ApiType.ScriptApi.TopLevelApi))
        )
        scriptApiTypes.forEach { type ->
            assertEquals(
                XMakeOverlayIdentifierClassification.SCRIPT_API_CALL,
                CallableClassificationMapping.xmakeOverlayKindForApi(api("script", type))
            )
        }
        assertEquals(
            XMakeOverlayIdentifierClassification.DESCRIPTION_BUILTIN_FUNCTION_CALL,
            CallableClassificationMapping.xmakeOverlayKindForApi(
                api(
                    "print",
                    ApiType.DescriptionApi.GlobalInterface,
                    DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION,
                ),
            )
        )
        assertEquals(
            XMakeOverlayIdentifierClassification.DESCRIPTION_API_CALL,
            CallableClassificationMapping.xmakeOverlayKindForApi(
                api(
                    "includes",
                    ApiType.DescriptionApi.GlobalInterface,
                    DescriptionApiRegistration.INTERPRETER_ROOT_CONTROL,
                ),
            )
        )
        assertEquals(
            XMakeOverlayIdentifierClassification.DESCRIPTION_API_CALL,
            CallableClassificationMapping.xmakeOverlayKindForApi(api("custom", ApiType.DescriptionApi.GlobalInterface))
        )
        listOf(
            ApiType.DescriptionApi.ConfigurationDomainEntry(ConfigurationDomainType.TARGET),
            ApiType.DescriptionApi.ConfigurationDomainEnd(ConfigurationDomainType.TARGET),
            ApiType.DescriptionApi.NamespaceEntry,
            ApiType.DescriptionApi.NamespaceEnd,
            ApiType.DescriptionApi.ConfigurationItem(ConfigurationDomainType.TARGET),
            ApiType.DescriptionApi.BuiltinModuleApi(ModulePath("core.project"))
        ).forEach { type ->
            assertEquals(
                XMakeOverlayIdentifierClassification.DESCRIPTION_API_CALL,
                CallableClassificationMapping.xmakeOverlayKindForApi(api("description", type))
            )
        }
    }

    private fun api(
        name: String,
        type: ApiType,
        registration: DescriptionApiRegistration = DescriptionApiRegistration.UNKNOWN,
    ): ApiModel = ApiModel(
        fullName = name,
        name = name,
        type = type,
        availability = ApiAvailability.DESCRIPTION_ONLY,
        registration = registration,
    )
}
