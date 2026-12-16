package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.XMakeTestData
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.catalog.buildProjectApiIndex
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import junit.framework.TestCase

/** Description calls from the recorded Xmake 3.0.9 export. */
class ProjectApiIndexDescriptionDomainTest : TestCase() {

    private val lookup = buildProjectApiIndex(XMakeTestData.apis())
    private val root = ApiLookupView.DESCRIPTION_GLOBAL_ROOT
    private val namespace = ApiLookupView.Direct(ExecutionScope.Description(DomainRoot.Namespace(name = "demo")))
    private val target = ApiLookupView.configuration(ConfigurationScopeKind.TARGET)
    private val packageScope = ApiLookupView.configuration(ConfigurationScopeKind.PACKAGE)

    fun testDeduplicatesDescriptionConfigurationItemsFromCatalog() {
        fun assertOfferedOnce(scope: ConfigurationScopeKind, name: String) {
            val items = lookup.availableTopLevelCallables(ApiLookupView.configuration(scope))
            assertEquals(name, 1, items.count { it.name == name && it.configurationScopeKind == scope })
            assertEquals(name, 1, lookup.findByName(name).count { it.configurationScopeKind == scope })
        }
        assertOfferedOnce(ConfigurationScopeKind.OPTION, "add_includedirs")
        assertOfferedOnce(ConfigurationScopeKind.TOOLCHAIN, "add_linkdirs")
    }

    fun testStructuralKeywordsOpenAtTheRootAndCloseInTheirOwnScope() {
        val entries = setOf("target", "option", "namespace")
        val keywords = entries + entries.map { "${it}_end" }
        for (name in keywords) {
            val api = requireNotNull(lookup.findByFullName(name)) { "Missing keyword $name" }
            assertTrue(name, api.type is ApiType.DescriptionApi)
            if (name.endsWith("_end")) assertEquals(name, api.displayText)
        }
        assertEquals(entries, availableNames(root).intersect(keywords))
        assertEquals(entries + "namespace_end", availableNames(namespace).intersect(keywords))
        assertEquals(setOf("target_end"), availableNames(target).intersect(keywords))
    }

    fun testDocsOnlyApiNamesStayUnsupportedWhenMissingFromXMakeShowExport() {
        for (name in listOf("package.on_installcmd", "package.before_installcmd", "package.after_installcmd")) {
            assertNull(name, lookup.findByFullName(name))
        }
    }

    fun testRootOnlyGlobalInterfacesStayOutOfConfigurationDomains() {
        val rootOnly = setOf("set_project", "set_config", "add_requires", "add_repositories")
        assertEquals(rootOnly, availableNames(root).intersect(rootOnly))
        assertEquals(emptySet<String>(), availableNames(target).intersect(rootOnly))
    }

    fun testDescriptionRootsUseTargetDefaultsEvenWhenAnotherScopeDefinesTheSameName() {
        val names = setOf("set_kind", "add_files", "add_defines")
        fun declarations(view: ApiLookupView) = lookup.availableTopLevelCallables(view)
            .filter { it.name in names }
            .map { it.fullName }.toSet()

        val defaults = setOf("target.set_kind", "target.add_files", "target.add_defines")
        for (view in listOf(root, namespace, target)) {
            assertEquals(view.toString(), defaults, declarations(view))
        }
        assertEquals(setOf("package.set_kind", "package.add_defines"), declarations(packageScope))
    }

    fun testUnknownConfigurationDomainFailsClosed() {
        val available = lookup.availableTopLevelCallables(ApiLookupView.configuration(ConfigurationScopeKind.UNKNOWN))

        assertTrue(available.none { it.type is ApiType.DescriptionApi.ConfigurationItem })
        val forbidden = setOf("add_files", "option_end", "set_default")
        assertEquals(emptySet<String>(), available.map { it.name }.intersect(forbidden))
    }

    fun testDescriptionBuiltinHelpersAreAvailableInConfigurationDomains() {
        val packageHelpers = setOf("ipairs", "pairs", "format", "print")
        val targetHelpers = setOf(
            "get_config", "has_package", "ipairs", "includes", "add_platformdirs",
            "add_toolchaindirs", "add_moduledirs", "add_plugindirs", "set_xmakever",
        )
        assertEquals(packageHelpers, availableNames(packageScope).intersect(packageHelpers))
        assertEquals(targetHelpers, availableNames(target).intersect(targetHelpers))
    }

    fun testAvailableTopLevelCallablesDoNotMixInBuiltinModulePaths() {
        val modules = lookup.visibleBuiltinModulePaths(root)
        assertTrue(modules.isNotEmpty())
        assertEquals(emptySet<String>(), availableNames(root).intersect(modules))
    }

    private fun availableNames(view: ApiLookupView): Set<String> =
        lookup.availableTopLevelCallables(view).map { it.name }.toSet()
}
