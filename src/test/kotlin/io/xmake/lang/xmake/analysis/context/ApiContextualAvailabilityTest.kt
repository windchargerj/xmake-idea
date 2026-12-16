package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.CrossDomainVisibleInterfaces

import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.catalog.buildProjectApiIndex
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.project.language.XMakeApis
import io.xmake.project.language.XMakeRuntimeApiRegistration
import junit.framework.TestCase

class ApiContextualAvailabilityTest : TestCase() {

    fun testUnknownLookupViewFailsClosed() {
        val api = buildProjectApiIndex(
            XMakeApis(descriptionBuiltinApis = listOf("set_project"))
        ).findByName("set_project").first()
        val context = ApiLookupView(DomainKind.UNKNOWN)

        assertFalse(ApiContextualAvailability.isAvailable(api, context))
        assertEquals("unknown domain", ApiContextualAvailability.describeContext(context))
    }

    fun testKeepsRootOnlyGlobalInterfaceAtDescriptionRoot() {
        val rootOnlyGlobalApis = listOf("set_project", "set_config", "add_requires")
        val lookup = buildProjectApiIndex(
            XMakeApis(
                descriptionBuiltinApis = rootOnlyGlobalApis,
                runtimeApiRegistrations = projectRegistrations(rootOnlyGlobalApis, "values"),
            )
        )

        rootOnlyGlobalApis.forEach { name ->
            val api = lookup.findByName(name).first()

            assertTrue(ApiContextualAvailability.isAvailable(api, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
            assertFalse(ApiContextualAvailability.isAvailable(api, ApiLookupView.configuration(ConfigurationDomainType.TARGET)))
            assertEquals(
                listOf("description domain"),
                ApiContextualAvailability.describeAvailabilities(listOf(api))
            )
        }
    }

    fun testExposesRuntimeVisibleRootFallbackInterfacesInConfigurationDomains() {
        val runtimeVisibleRootFallbackApis = listOf(
            "includes",
            "set_xmakever",
            "add_moduledirs",
            "add_platformdirs",
            "add_plugindirs",
            "add_toolchaindirs",
        )
        val lookup = buildProjectApiIndex(
            XMakeApis(
                descriptionBuiltinApis = runtimeVisibleRootFallbackApis,
                runtimeApiRegistrations = projectRegistrations(
                    listOf(
                        "add_moduledirs",
                        "add_platformdirs",
                        "add_plugindirs",
                        "add_toolchaindirs",
                    ),
                    "custom",
                ),
            )
        )

        runtimeVisibleRootFallbackApis.forEach { name ->
            val api = lookup.findByName(name).first()

            assertTrue(ApiContextualAvailability.isAvailable(api, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
            ConfigurationDomainType.builtins.forEach { domainType ->
                assertTrue(
                    "$name should be available in configuration domain ($domainType)",
                    ApiContextualAvailability.isAvailable(api, ApiLookupView.configuration(domainType)),
                )
            }
            assertFalse(CrossDomainVisibleInterfaces.isBuiltinFunctionInterface(api.registration))
        }
    }

    fun testExposesDescriptionBuiltinHelpersInConfigurationDomains() {
        val api = buildProjectApiIndex(
            XMakeApis(
                descriptionBuiltinApis = listOf("ipairs"),
                scriptBuiltinApis = listOf("ipairs"),
            )
        ).findByName("ipairs").first()

        assertTrue(ApiContextualAvailability.isAvailable(api, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertTrue(ApiContextualAvailability.isAvailable(api, ApiLookupView.configuration(ConfigurationDomainType.TARGET)))
        assertEquals(
            listOf(
                "description domain",
                "configuration domain (all types)"
            ),
            ApiContextualAvailability.describeAvailabilities(listOf(api))
        )
    }

    fun testFunctionAcceptsTheApiOfEveryScopeItIsCalledIn() {
        val lookup = buildProjectApiIndex(
            XMakeApis(descriptionScopeApis = listOf("target.set_kind", "option.set_showmenu"))
        )
        val setKind = lookup.findByName("set_kind").first()
        val setShowmenu = lookup.findByName("set_showmenu").first()
        val calledInTargetAndOption = ApiLookupView(
            domain = DomainKind.CONFIGURATION,
            configurationType = ConfigurationDomainType.TARGET,
            callingScopes = listOf(
                ApiLookupView.configuration(ConfigurationDomainType.TARGET),
                ApiLookupView.configuration(ConfigurationDomainType.OPTION),
            )
        )
        val calledInRuleAndToolchain = ApiLookupView(
            domain = DomainKind.CONFIGURATION,
            configurationType = ConfigurationDomainType.RULE,
            callingScopes = listOf(
                ApiLookupView.configuration(ConfigurationDomainType.RULE),
                ApiLookupView.configuration(ConfigurationDomainType.TOOLCHAIN),
            )
        )

        assertTrue(ApiContextualAvailability.isAvailable(setKind, calledInTargetAndOption))
        assertTrue(ApiContextualAvailability.isAvailable(setShowmenu, calledInTargetAndOption))
        assertEquals(
            "configuration domain (target) or configuration domain (option)",
            ApiContextualAvailability.describeContext(calledInTargetAndOption)
        )
        assertFalse(ApiContextualAvailability.isAvailable(setShowmenu, calledInRuleAndToolchain))
    }

    fun testCompletionOffersTheApiOfEveryScopeAFunctionIsCalledIn() {
        val lookup = buildProjectApiIndex(
            XMakeApis(descriptionScopeApis = listOf("target.set_kind", "option.set_showmenu"))
        )
        val calledInTargetAndOption = ApiLookupView(
            domain = DomainKind.CONFIGURATION,
            configurationType = ConfigurationDomainType.TARGET,
            callingScopes = listOf(
                ApiLookupView.configuration(ConfigurationDomainType.TARGET),
                ApiLookupView.configuration(ConfigurationDomainType.OPTION),
            )
        )

        val calledInTargetOnly = ApiLookupView.configuration(ConfigurationDomainType.TARGET)

        val offered = lookup.availableTopLevelCallables(calledInTargetAndOption).map { it.name }

        assertTrue(offered.containsAll(listOf("set_kind", "set_showmenu")))
        assertFalse(lookup.availableTopLevelCallables(calledInTargetOnly).any { it.name == "set_showmenu" })
    }

    fun testFunctionWithUnknownCallersAcceptsEveryApi() {
        val setProject = buildProjectApiIndex(
            XMakeApis(descriptionBuiltinApis = listOf("set_project"))
        ).findByName("set_project").first()
        val insideFunctionOfUnknownCallers = ApiLookupView(
            domain = DomainKind.CONFIGURATION,
            configurationType = ConfigurationDomainType.TARGET,
            callersUnknown = true
        )

        assertTrue(ApiContextualAvailability.isAvailable(setProject, insideFunctionOfUnknownCallers))
    }

    private fun projectRegistrations(
        names: Iterable<String>,
        apiType: String,
    ): List<XMakeRuntimeApiRegistration> = names.map { name ->
        XMakeRuntimeApiRegistration(
            name = name,
            provider = "project.apis",
            apiType = apiType,
        )
    }
}
