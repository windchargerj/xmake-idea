package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability.Availability
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.CrossDomainVisibleInterfaces

import io.xmake.lang.xmake.analysis.lookup.ExecutionScope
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
        val context = ApiLookupView.Direct(ExecutionScope.Unknown)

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
        val calledInTargetAndOption = callers(ConfigurationDomainType.TARGET, ConfigurationDomainType.OPTION)
        val calledInRuleAndToolchain = callers(ConfigurationDomainType.RULE, ConfigurationDomainType.TOOLCHAIN)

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
        val calledInTargetAndOption = callers(ConfigurationDomainType.TARGET, ConfigurationDomainType.OPTION)

        val calledInTargetOnly = ApiLookupView.configuration(ConfigurationDomainType.TARGET)

        val offered = lookup.availableTopLevelCallables(calledInTargetAndOption).map { it.name }

        assertTrue(offered.containsAll(listOf("set_kind", "set_showmenu")))
        assertFalse(lookup.availableTopLevelCallables(calledInTargetOnly).any { it.name == "set_showmenu" })
    }

    fun testUnknownCallersSuppressAvailabilityErrorsWithoutResolvingApis() {
        val lookup = buildProjectApiIndex(
            XMakeApis(
                descriptionBuiltinApis = listOf("set_project"),
                descriptionScopeApis = listOf("target.set_kind"),
                scriptBuiltinApis = listOf("import"),
            )
        )
        val context = ApiLookupView.UnknownCallers(ExecutionScope.Configuration(setOf(ConfigurationDomainType.TARGET)))
        for (name in listOf("set_project", "set_kind", "import")) {
            val api = lookup.findByName(name).first()
            assertFalse(ApiContextualAvailability.isAvailable(api, context))
            assertEquals(Availability.UNKNOWN, ApiContextualAvailability.availabilityOf(api, context))
        }
        assertEquals("unknown callers", ApiContextualAvailability.describeContext(context))
        assertTrue(lookup.availableTopLevelCallables(context.forCompletion()).any { it.name == "set_kind" })
        assertFalse(lookup.availableTopLevelCallables(context.forCompletion()).any { it.name == "import" })
    }

    fun testJoinedConfigurationRetainsUncertaintyOnlyForThePossibleKinds() {
        val lookup = buildProjectApiIndex(
            XMakeApis(descriptionScopeApis = listOf("target.set_kind", "option.set_showmenu", "package.set_urls"))
        )
        val kinds = setOf(ConfigurationDomainType.OPTION, ConfigurationDomainType.TARGET)
        val context = ApiLookupView.Direct(ExecutionScope.Configuration(kinds))
        val setKind = lookup.findByName("set_kind").first()
        val setUrls = lookup.findByName("set_urls").first()

        assertFalse(ApiContextualAvailability.isAvailable(setKind, context))
        assertEquals(Availability.UNKNOWN, ApiContextualAvailability.availabilityOf(setKind, context))
        assertEquals(Availability.UNAVAILABLE, ApiContextualAvailability.availabilityOf(setUrls, context))
        assertEquals("configuration domain (option or target)", ApiContextualAvailability.describeContext(context))
    }

    fun testMixedCallersExposeBothModuleSetsRegardlessOfPrimary() {
        val lookup = buildProjectApiIndex(
            XMakeApis(
                descriptionBuiltinModuleApis = listOf("os.getenv"),
                scriptBuiltinModuleApis = listOf("io.read"),
            )
        )
        val scopes = listOf(ExecutionScope.Description(), ExecutionScope.Script())
        for (order in listOf(scopes, scopes.reversed())) {
            val context = ApiLookupView.Callers(order)
            assertTrue(context.hasScriptScope)
            assertTrue(context.includesEnvironmentBindings)
            assertFalse(context.allScopes { it.isScript })
            assertNull(context.commonDescriptionApiScopeKind)
            assertTrue(lookup.visibleBuiltinModulePaths(context).containsAll(listOf("os", "io")))
        }
    }

    private fun callers(vararg kinds: ConfigurationDomainType) =
        ApiLookupView.Callers(kinds.map { ExecutionScope.Configuration(setOf(it)) })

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
