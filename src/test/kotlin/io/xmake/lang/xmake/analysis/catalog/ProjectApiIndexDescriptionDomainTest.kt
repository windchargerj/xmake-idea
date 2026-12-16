package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind

class ProjectApiIndexDescriptionDomainTest : XMakeTestCase() {

    fun testDeduplicatesDescriptionConfigurationItemsFromCatalog() {
        val lookup = project.xmakeAnalysis.catalog

        fun assertOfferedOnce(scope: ConfigurationScopeKind, name: String) {
            val items = lookup.availableTopLevelCallables(ApiLookupView.configuration(scope))
            assertEquals(1, items.count { it.name == name && it.configurationScopeKind == scope })
            assertEquals(1, lookup.findByName(name).count { it.configurationScopeKind == scope })
        }
        assertOfferedOnce(ConfigurationScopeKind.OPTION, "add_includedirs")
        assertOfferedOnce(ConfigurationScopeKind.TOOLCHAIN, "add_linkdirs")
    }

    fun testDescriptionAvailabilitySamplesStayAligned() {
        val lookup = project.xmakeAnalysis.catalog

        val globalNames = lookup.availableNames(ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
        val targetDomainNames = lookup.availableNames(ApiLookupView.configuration(ConfigurationScopeKind.TARGET))

        assertContainsNames(globalNames, listOf("set_project", "target", "add_files"))
        assertContainsNames(
            targetDomainNames,
            listOf("add_files", "ipairs", "includes", "add_platformdirs", "add_toolchaindirs"),
        )
        assertDoesNotContainNames(
            targetDomainNames,
            listOf("set_project", "target", "add_requires", "add_repositories"),
        )
        assertDoesNotContainNames(globalNames, listOf("option_end"))
    }

    fun testStructuralEndDisplayTextUsesEndKeyword() {
        val lookup = project.xmakeAnalysis.catalog

        assertEquals("target_end", lookup.findByName("target_end").first().displayText)
        assertEquals("option_end", lookup.findByName("option_end").first().displayText)
        assertEquals("namespace_end", lookup.findByName("namespace_end").first().displayText)
    }

    fun testStructuralDomainKeywordsAreDescriptionApis() {
        val lookup = project.xmakeAnalysis.catalog

        listOf("target", "target_end", "option", "option_end", "namespace", "namespace_end").forEach { name ->
            val api = requireNotNull(lookup.findByFullName(name)) { "$name should exist in test API index" }

            assertTrue("$name should be a description domain keyword", api.type is ApiType.DescriptionApi)
        }
    }

    fun testDocsOnlyApiNamesStayUnsupportedWhenMissingFromXMakeShowExport() {
        val lookup = project.xmakeAnalysis.catalog

        listOf("package.on_installcmd", "package.before_installcmd", "package.after_installcmd").forEach { fullName ->
            assertNull("$fullName should stay unsupported when absent from xmake show API export", lookup.findByFullName(fullName))
        }
    }

    fun testRootOnlyGlobalInterfacesStayOutOfConfigurationDomains() {
        val lookup = project.xmakeAnalysis.catalog

        val globalNames = lookup.availableNames(ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
        val targetDomainNames = lookup.availableNames(ApiLookupView.configuration(ConfigurationScopeKind.TARGET))
        val rootOnlyGlobalApis = setOf(
            "set_project",
            "set_config",
            "add_requires",
            "add_repositories"
        )

        assertContainsNames(globalNames, rootOnlyGlobalApis)
        assertDoesNotContainNames(targetDomainNames, rootOnlyGlobalApis)
    }

    fun testTargetConfigurationItemsAreAvailableAsRootScopeTargetDefaults() {
        val lookup = project.xmakeAnalysis.catalog

        val globalNames = lookup.availableNames(ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
        val namespaceNames = lookup.availableTopLevelCallables(
            ApiLookupView.Direct(ExecutionScope.Description(DomainRoot.Namespace(name = "demo")))
        ).map { it.name }.toSet()
        val packageNames = lookup.availableNames(ApiLookupView.configuration(ConfigurationScopeKind.PACKAGE))

        assertContainsNames(globalNames, listOf("add_defines", "add_files"))
        assertContainsNames(namespaceNames, listOf("set_kind"))
        assertDoesNotContainNames(packageNames, listOf("add_files"))
    }

    fun testUnknownConfigurationDomainFailsClosed() {
        val lookup = project.xmakeAnalysis.catalog
        val available = lookup.availableTopLevelCallables(ApiLookupView.configuration(ConfigurationScopeKind.UNKNOWN))

        assertTrue(available.none { it.type is ApiType.DescriptionApi.ConfigurationItem })
        assertDoesNotContainNames(available.map { it.name }.toSet(), listOf("add_files", "option_end", "set_default"))
    }

    fun testDescriptionBuiltinHelpersAreAvailableInConfigurationDomains() {
        val lookup = project.xmakeAnalysis.catalog

        val packageDomainNames = lookup.availableNames(ApiLookupView.configuration(ConfigurationScopeKind.PACKAGE))
        val targetDomainNames = lookup.availableNames(ApiLookupView.configuration(ConfigurationScopeKind.TARGET))

        assertContainsNames(packageDomainNames, listOf("ipairs", "pairs", "format", "print"))
        assertContainsNames(targetDomainNames, listOf("get_config", "has_package"))
        assertContainsNames(
            targetDomainNames,
            listOf("add_moduledirs", "add_plugindirs", "set_xmakever", "includes"),
        )
    }

    fun testAvailableTopLevelCallablesDoNotMixInBuiltinModulePaths() {
        val lookup = project.xmakeAnalysis.catalog

        val globalCallableNames = lookup.availableNames(ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
        val globalBuiltinModulePaths = lookup.visibleBuiltinModulePaths(ApiLookupView.DESCRIPTION_GLOBAL_ROOT)

        assertContainsNames(globalCallableNames, listOf("set_project", "target"))
        assertTrue(globalBuiltinModulePaths.isNotEmpty())
        assertTrue(globalBuiltinModulePaths.none(globalCallableNames::contains))
    }

    private fun ProjectApiCatalog.availableNames(view: ApiLookupView): Set<String> =
        availableTopLevelCallables(view).map { it.name }.toSet()

    private fun assertContainsNames(actualNames: Set<String>, expectedNames: Iterable<String>) {
        expectedNames.forEach { name ->
            assertTrue("$name should be available", name in actualNames)
        }
    }

    private fun assertDoesNotContainNames(actualNames: Set<String>, unexpectedNames: Iterable<String>) {
        unexpectedNames.forEach { name ->
            assertFalse("$name should not be available", name in actualNames)
        }
    }
}
