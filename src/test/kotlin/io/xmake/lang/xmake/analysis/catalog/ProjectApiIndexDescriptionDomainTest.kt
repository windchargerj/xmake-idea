package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.context.DomainRoot
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType

class ProjectApiIndexDescriptionDomainTest : XMakeTestCase() {

    fun testDeduplicatesDescriptionConfigurationItemsFromCatalog() {
        val lookup = project.testProjectApiIndex()

        assertEquals(
            1,
            lookup.configurationItems(ConfigurationDomainType.OPTION).count { it.name == "add_includedirs" })
        assertEquals(
            1,
            lookup.configurationItems(ConfigurationDomainType.TOOLCHAIN).count { it.name == "add_linkdirs" })
    }

    fun testDescriptionAvailabilitySamplesStayAligned() {
        val lookup = project.testProjectApiIndex()

        val globalNames = lookup.availableNames(ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
        val targetDomainNames = lookup.availableNames(ApiLookupView.configuration(ConfigurationDomainType.TARGET))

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
        val lookup = project.testProjectApiIndex()

        assertEquals("target_end", lookup.findByName("target_end").first().displayText)
        assertEquals("option_end", lookup.findByName("option_end").first().displayText)
        assertEquals("namespace_end", lookup.findByName("namespace_end").first().displayText)
    }

    fun testStructuralDomainKeywordsAreDescriptionApis() {
        val lookup = project.testProjectApiIndex()

        listOf("target", "target_end", "option", "option_end", "namespace", "namespace_end").forEach { name ->
            val api = requireNotNull(lookup.findByFullName(name)) { "$name should exist in test API index" }

            assertTrue("$name should be a description domain keyword", api.type is ApiType.DescriptionApi)
        }
    }

    fun testDocsOnlyApiNamesStayUnsupportedWhenMissingFromXMakeShowExport() {
        val lookup = project.testProjectApiIndex()

        listOf("package.on_installcmd", "package.before_installcmd", "package.after_installcmd").forEach { fullName ->
            assertNull("$fullName should stay unsupported when absent from xmake show API export", lookup.findByFullName(fullName))
        }
    }

    fun testRootOnlyGlobalInterfacesStayOutOfConfigurationDomains() {
        val lookup = project.testProjectApiIndex()

        val globalNames = lookup.availableNames(ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
        val targetDomainNames = lookup.availableNames(ApiLookupView.configuration(ConfigurationDomainType.TARGET))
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
        val lookup = project.testProjectApiIndex()

        val globalNames = lookup.availableNames(ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
        val namespaceNames = lookup.availableTopLevelCallables(
            ApiLookupView(
                domain = DomainKind.DESCRIPTION,
                root = DomainRoot.Namespace(name = "demo")
            )
        ).map { it.name }.toSet()
        val packageNames = lookup.availableNames(ApiLookupView.configuration(ConfigurationDomainType.PACKAGE))

        assertContainsNames(globalNames, listOf("add_defines", "add_files"))
        assertContainsNames(namespaceNames, listOf("set_kind"))
        assertDoesNotContainNames(packageNames, listOf("add_files"))
    }

    fun testUnknownConfigurationDomainFailsClosed() {
        val lookup = project.testProjectApiIndex()
        val names = lookup.availableNames(ApiLookupView.configuration(ConfigurationDomainType.UNKNOWN))

        assertTrue(lookup.configurationItems(ConfigurationDomainType.UNKNOWN).isEmpty())
        assertDoesNotContainNames(names, listOf("add_files", "option_end", "set_default"))
    }

    fun testDescriptionBuiltinHelpersAreAvailableInConfigurationDomains() {
        val lookup = project.testProjectApiIndex()

        val packageDomainNames = lookup.availableNames(ApiLookupView.configuration(ConfigurationDomainType.PACKAGE))
        val targetDomainNames = lookup.availableNames(ApiLookupView.configuration(ConfigurationDomainType.TARGET))

        assertContainsNames(packageDomainNames, listOf("ipairs", "pairs", "format", "print"))
        assertContainsNames(targetDomainNames, listOf("get_config", "has_package"))
        assertContainsNames(
            targetDomainNames,
            listOf("add_moduledirs", "add_plugindirs", "set_xmakever", "includes"),
        )
    }

    fun testAvailableTopLevelCallablesDoNotMixInBuiltinModulePaths() {
        val lookup = project.testProjectApiIndex()

        val globalCallableNames = lookup.availableNames(ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
        val globalBuiltinModulePaths = lookup.visibleBuiltinModulePaths(ApiLookupView.DESCRIPTION_GLOBAL_ROOT)

        assertContainsNames(globalCallableNames, listOf("set_project", "target"))
        assertTrue(globalBuiltinModulePaths.isNotEmpty())
        assertTrue(globalBuiltinModulePaths.none(globalCallableNames::contains))
    }

    private fun ProjectApiIndex.availableNames(view: ApiLookupView): Set<String> =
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
