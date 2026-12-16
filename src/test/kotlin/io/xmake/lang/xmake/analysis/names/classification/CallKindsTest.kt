package io.xmake.lang.xmake.analysis.names.classification

import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.DescriptionApiRegistration
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCall
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class CallKindsTest : TestCase() {

    fun testStructuralScopeCallsKeepTheirExistingClassification() {
        assertEquals(
            ScopeCallKind.CONFIGURATION_DOMAIN_ENTRY,
            CallKinds.forScope(
                DescriptionScopeCall.ConfigurationEntry(ConfigurationScopeKind.TARGET)
            )
        )
        assertEquals(
            ScopeCallKind.CONFIGURATION_DOMAIN_END,
            CallKinds.forScope(
                DescriptionScopeCall.ConfigurationEnd(ConfigurationScopeKind.TARGET)
            )
        )
        assertEquals(
            ScopeCallKind.NAMESPACE_ENTRY,
            CallKinds.forScope(DescriptionScopeCall.NamespaceEntry)
        )
        assertEquals(
            ScopeCallKind.NAMESPACE_END,
            CallKinds.forScope(DescriptionScopeCall.NamespaceEnd)
        )
    }

    fun testApiTypesKeepTheirExistingOverlayClassification() {
        val scriptApiTypes = listOf(
            ApiType.ScriptApi.BuiltinModuleApi(ModulePath("core.base")),
            ApiType.ScriptApi.ExtensionModuleApi(ModulePath("core.tools")),
            ApiType.ScriptApi.InstanceApi(InstanceType("target"))
        )
        assertEquals(
            XMakeCallKind.SCRIPT_BUILTIN_FUNCTION_CALL,
            CallKinds.forApi(api("script", ApiType.ScriptApi.TopLevelApi))
        )
        scriptApiTypes.forEach { type ->
            assertEquals(
                XMakeCallKind.SCRIPT_API_CALL,
                CallKinds.forApi(api("script", type))
            )
        }
        assertEquals(
            XMakeCallKind.DESCRIPTION_BUILTIN_FUNCTION_CALL,
            CallKinds.forApi(
                api(
                    "print",
                    ApiType.DescriptionApi.GlobalInterface,
                    DescriptionApiRegistration.INTERPRETER_BUILTIN_FUNCTION,
                ),
            )
        )
        assertEquals(
            XMakeCallKind.DESCRIPTION_API_CALL,
            CallKinds.forApi(
                api(
                    "includes",
                    ApiType.DescriptionApi.GlobalInterface,
                    DescriptionApiRegistration.INTERPRETER_ROOT_CONTROL,
                ),
            )
        )
        assertEquals(
            XMakeCallKind.DESCRIPTION_API_CALL,
            CallKinds.forApi(api("custom", ApiType.DescriptionApi.GlobalInterface))
        )
        listOf(
            ApiType.DescriptionApi.ConfigurationDomainEntry(ConfigurationScopeKind.TARGET),
            ApiType.DescriptionApi.ConfigurationDomainEnd(ConfigurationScopeKind.TARGET),
            ApiType.DescriptionApi.NamespaceEntry,
            ApiType.DescriptionApi.NamespaceEnd,
            ApiType.DescriptionApi.ConfigurationItem(ConfigurationScopeKind.TARGET),
            ApiType.DescriptionApi.BuiltinModuleApi(ModulePath("core.project"))
        ).forEach { type ->
            assertEquals(
                XMakeCallKind.DESCRIPTION_API_CALL,
                CallKinds.forApi(api("description", type))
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
