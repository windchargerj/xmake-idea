package io.xmake.lang.xmake.catalog.api

import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ApiTypeTest : TestCase() {

    fun testDescriptionDomainApiExposesDomainProjectionAndDisplayText() {
        val entry = ApiType.DescriptionApi.ConfigurationDomainEntry(ConfigurationDomainType.TARGET)
        val end = ApiType.DescriptionApi.ConfigurationDomainEnd(ConfigurationDomainType.TARGET)
        val item = ApiType.DescriptionApi.ConfigurationItem(ConfigurationDomainType.TARGET)

        assertEquals(ConfigurationDomainType.TARGET, entry.domainType)
        assertEquals(ConfigurationDomainType.TARGET, end.domainType)
        assertEquals(ConfigurationDomainType.TARGET, item.domainType)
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
        assertNull(apiType.domainType)
        assertFalse(apiType.isModuleApi)
    }
}
