package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeApiName
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiFacts
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiRegistrationFact
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeEnvironment
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class RuntimeApiModelProjectionTest : TestCase() {

    fun testExplicitScopesUseLastNonemptyTypeAndMissingScopesUseFirstRegistration() {
        val facts = XMakeRuntimeApiFacts(
            descriptionScopeApis = names("target.add_files", "extra.set_name"),
            runtimeApiRegistrations = listOf(
                registration("target.add_files", "paths"),
                registration("target.add_files", "values"),
                registration("target.add_files", "", "vendor"),
                registration("target.add_links", "paths"),
                registration("target.add_links", "values"),
                registration("pack.set_name", "custom"),
                registration("unknown.set_name", "custom"),
                registration("platform.set_name", "custom"),
                registration("target.", "values"),
            ),
            environment = XMakeRuntimeEnvironment(projectScopeKinds = listOf("pack", "platform")),
        )

        val models = RuntimeApiModelProjection.project(XMakeApiCatalog.from(facts)).description

        assertEquals(
            listOf("extra.set_name", "target.add_files", "pack.set_name", "target.add_links"),
            models.map { it.fullName },
        )
        assertEquals(listOf(null, "values", "custom", "paths"), models.map { it.xmakeApiType })
        val pack = models.single { it.fullName == "pack.set_name" }
        assertEquals(ConfigurationDomainType.Custom("pack"), pack.configurationDomainType)
        assertTrue(models.all { it.availability == ApiAvailability.CONFIGURATION_ONLY })
    }

    fun testEachModuleFamilyKeepsItsOwnNameBoundaryAndAvailability() {
        val facts = XMakeRuntimeApiFacts(
            descriptionBuiltinModuleApis = names("", "os.path.join"),
            scriptBuiltinModuleApis = names(" ", "os.path.join"),
            scriptExtensionModuleApis = names("", "os.path.join"),
            scriptCallableModuleApis = names("", "os.path.join"),
            scriptInstanceApis = names("target:sourcefiles"),
        )

        val models = RuntimeApiModelProjection.project(XMakeApiCatalog.from(facts))
        val builtin = models.description.single()
        assertEquals(ApiType.DescriptionApi.BuiltinModuleApi(ModulePath("os")), builtin.type)
        assertEquals("path.join", builtin.name)
        assertEquals(ApiAvailability.DESCRIPTION_AND_CONFIGURATION, builtin.availability)
        assertEquals(
            listOf(
                ApiType.ScriptApi.BuiltinModuleApi(ModulePath("os")),
                ApiType.ScriptApi.ExtensionModuleApi(ModulePath("os.path")),
                ApiType.ScriptApi.CallableExtensionModule(ModulePath("os.path.join")),
                ApiType.ScriptApi.InstanceApi(InstanceType("target")),
            ),
            models.script.map { it.type },
        )
        assertEquals(listOf("path.join", "join", "join", "sourcefiles"), models.script.map { it.name })
        assertTrue(models.script.all { it.availability == ApiAvailability.SCRIPT_ONLY })
    }

    private fun names(vararg names: String) = names.map(::XMakeApiName)

    private fun registration(name: String, type: String, provider: String = "project.apis") =
        XMakeRuntimeApiRegistrationFact(XMakeApiName(name), provider, type)
}
