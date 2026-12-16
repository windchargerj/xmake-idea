package io.xmake.lang.xmake.catalog.api

import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ApiTypeTest : TestCase() {

    fun testDescriptionApiExposesConfigurationScopeKindAndDisplayText() {
        val entry = ApiType.DescriptionApi.ConfigurationDomainEntry(ConfigurationScopeKind.TARGET)
        val end = ApiType.DescriptionApi.ConfigurationDomainEnd(ConfigurationScopeKind.TARGET)
        val item = ApiType.DescriptionApi.ConfigurationItem(ConfigurationScopeKind.TARGET)

        assertEquals(ConfigurationScopeKind.TARGET, entry.configurationScopeKind)
        assertEquals(ConfigurationScopeKind.TARGET, end.configurationScopeKind)
        assertEquals(ConfigurationScopeKind.TARGET, item.configurationScopeKind)
        assertEquals("target", entry.displayText)
        assertEquals("target_end", end.displayText)
        assertEquals("target", item.displayText)
        assertFalse(entry.isModuleApi)
    }

    fun testModuleApiExposesModuleProjection() {
        val descriptionModule = ApiType.DescriptionApi.BuiltinModuleApi(ModulePath("os"))
        val scriptModule = ApiType.ScriptApi.BuiltinModuleApi(ModulePath("io"))
        val extensionModule = ApiType.ScriptApi.ExtensionModuleApi(ModulePath("core.project.project"))

        assertEquals(ModulePath("os"), descriptionModule.modulePath)
        assertEquals(ModulePath("io"), scriptModule.modulePath)
        assertEquals(ModulePath("core.project.project"), extensionModule.modulePath)
        assertTrue(descriptionModule.isModuleApi)
        assertTrue(scriptModule.isModuleApi)
        assertTrue(extensionModule.isModuleApi)

        val callableModule = ApiType.ScriptApi.CallableExtensionModule(ModulePath("target.action.install"))
        assertEquals(ModulePath("target.action.install"), callableModule.modulePath)
        assertTrue(callableModule.isModuleApi)
    }

    fun testInstanceApiExposesInstanceProjection() {
        val instanceType = InstanceType("target")
        val apiType = ApiType.ScriptApi.InstanceApi(instanceType)

        assertEquals(instanceType, apiType.instanceType)
        assertEquals("target", apiType.displayText)
        assertNull(apiType.modulePath)
        assertNull(apiType.configurationScopeKind)
        assertFalse(apiType.isModuleApi)
    }
}
