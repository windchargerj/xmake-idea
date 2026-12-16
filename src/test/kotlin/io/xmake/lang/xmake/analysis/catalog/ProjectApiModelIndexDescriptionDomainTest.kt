package io.xmake.lang.xmake.analysis.catalog


import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.catalog.buildProjectApiIndex
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.script.modules.ModulePath
import io.xmake.project.language.XMakeApis
import io.xmake.project.language.XMakeRuntimeApiRegistration
import junit.framework.TestCase

class ProjectApiModelIndexDescriptionDomainTest : TestCase() {

    fun testDomainEndOnlyAvailableInMatchingDomain() {
        val lookup = buildProjectApiIndex(XMakeApis())
        val optionEnd = lookup.findByName("option_end").first()

        assertTrue(ApiContextualAvailability.isAvailable(optionEnd, ApiLookupView.configuration(ConfigurationScopeKind.OPTION)))
        assertFalse(ApiContextualAvailability.isAvailable(optionEnd, ApiLookupView.configuration(ConfigurationScopeKind.TARGET)))
    }

    fun testScriptOnlyModuleReferenceDoesNotResolveInDescriptionDomain() {
        val lookup = buildProjectApiIndex(
            XMakeApis(scriptBuiltinModuleApis = listOf("io.read"))
        )
        val selector = QualifiedApiSelector.ModuleFunction(modulePath = ModulePath("io"), functionName = "read")

        assertNull(lookup.findApiByQualifiedSelector(selector, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertNotNull(lookup.findApiByQualifiedSelector(selector, ApiLookupView.SCRIPT_GLOBAL_ROOT))
    }

    fun testBuiltinModuleAvailabilityKeepsDescriptionAndScriptBucketsSeparate() {
        val lookup = buildProjectApiIndex(
            XMakeApis(
                descriptionBuiltinModuleApis = listOf("os.getenv"),
                scriptBuiltinModuleApis = listOf("os.cd")
            )
        )

        assertNotNull(
            lookup.findApiByQualifiedSelector(
                QualifiedApiSelector.ModuleFunction(modulePath = ModulePath("os"), functionName = "getenv"),
                ApiLookupView.DESCRIPTION_GLOBAL_ROOT
            )
        )
        assertNull(
            lookup.findApiByQualifiedSelector(
                QualifiedApiSelector.ModuleFunction(modulePath = ModulePath("os"), functionName = "cd"),
                ApiLookupView.DESCRIPTION_GLOBAL_ROOT
            )
        )
        assertNotNull(
            lookup.findApiByQualifiedSelector(
                QualifiedApiSelector.ModuleFunction(modulePath = ModulePath("os"), functionName = "cd"),
                ApiLookupView.SCRIPT_GLOBAL_ROOT
            )
        )
    }

    fun testUnknownLookupViewHasNoAvailableCatalogSurface() {
        val lookup = buildProjectApiIndex(XMakeApis())
        val context = ApiLookupView.Direct(ExecutionScope.Unknown)

        assertTrue(lookup.availableTopLevelCallables(context).isEmpty())
        assertTrue(lookup.visibleBuiltinModulePaths(context).isEmpty())
    }

    fun testRootSetPolicyIsTheTargetScopedApiTheInterpreterUses() {
        val lookup = buildProjectApiIndex(
            XMakeApis(
                descriptionScopeApis = listOf("target.set_policy", "package.set_policy")
            )
        )

        val policies = lookup.findByName("set_policy")
        assertEquals(setOf("target.set_policy", "package.set_policy"), policies.map { it.fullName }.toSet())
        assertTrue(
            ApiContextualAvailability.isAvailable(
                policies.single { it.fullName == "target.set_policy" },
                ApiLookupView.DESCRIPTION_GLOBAL_ROOT,
            )
        )
        assertTrue(
            ApiContextualAvailability.isAvailable(
                policies.single { it.fullName == "target.set_policy" },
                ApiLookupView.configuration(ConfigurationScopeKind.TARGET),
            )
        )
    }

    fun testGlobalSetPolicyIsFoundWhenRuntimeExportProvidesIt() {
        val lookup = buildProjectApiIndex(
            XMakeApis(
                descriptionBuiltinApis = listOf("set_policy"),
                descriptionScopeApis = listOf("target.set_policy", "package.set_policy")
            )
        )

        val globalPolicy = requireNotNull(lookup.findByFullName("set_policy"))
        assertEquals(ApiType.DescriptionApi.GlobalInterface, globalPolicy.type)
        assertTrue(ApiContextualAvailability.isAvailable(globalPolicy, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertEquals(
            listOf("package.set_policy", "set_policy", "target.set_policy"),
            lookup.findByName("set_policy").map { it.fullName }.sorted(),
        )
    }

    fun testTaskDomainOnlyIncludesTheTaskItems() {
        val lookup = buildProjectApiIndex(XMakeApis())
        val taskNames = lookup.availableTopLevelCallables(ApiLookupView.configuration(ConfigurationScopeKind.TASK))
            .filter { it.configurationScopeKind == ConfigurationScopeKind.TASK }
            .map { it.name }.toSet()

        assertNotNull(lookup.findByFullName("task"))
        assertNotNull(lookup.findByFullName("task_end"))
        assertContainsNames(taskNames, listOf("set_category", "set_menu", "on_run"))
        listOf("task.set_category", "task.set_menu", "task.on_run").forEach { fullName ->
            val api = requireNotNull(lookup.findByFullName(fullName))
            assertTrue(ApiContextualAvailability.isAvailable(api, ApiLookupView.configuration(ConfigurationScopeKind.TASK)))
        }
        assertNull(lookup.findByFullName("task.add_files"))
        assertNull(lookup.findByFullName("task.set_kind"))
    }

    fun testAnExportedTaskItemIsFoundOnce() {
        val lookup = buildProjectApiIndex(
            XMakeApis(
                descriptionScopeApis = listOf("task.set_menu")
            )
        )

        val taskSetMenu = lookup.findByName("set_menu").filter { it.fullName == "task.set_menu" }

        assertEquals(1, taskSetMenu.size)
    }

    fun testRuntimeScopeKindSynthesizesEntryEndAndProjectsScopeItems() {
        val xpackKind = ConfigurationScopeKind.Custom("xpack")
        val componentKind = ConfigurationScopeKind.Custom("xpack_component")
        val lookup = buildProjectApiIndex(
            XMakeApis(
                descriptionScopeApis = listOf("target.set_kind", "xpack_component.set_title"),
                runtimeApiRegistrations = listOf(
                    XMakeRuntimeApiRegistration("xpack.set_formats", "interpreter.api_definitions", "values"),
                    XMakeRuntimeApiRegistration("task.set_menu", "interpreter.api_definitions", "table"),
                ),
                projectScopeKinds = listOf("target", "task", "xpack", "xpack_component"),
            )
        )

        val xpackEntry = requireNotNull(lookup.findByFullName("xpack"))
        assertEquals(ApiType.DescriptionApi.ConfigurationDomainEntry(xpackKind), xpackEntry.type)
        assertTrue(
            lookup.availableTopLevelCallables(ApiLookupView.DESCRIPTION_GLOBAL_ROOT)
                .any { it.fullName == "xpack" }
        )

        val xpackEnd = requireNotNull(lookup.findByFullName("xpack_end"))
        assertEquals(ApiType.DescriptionApi.ConfigurationDomainEnd(xpackKind), xpackEnd.type)
        assertTrue(ApiContextualAvailability.isAvailable(xpackEnd, ApiLookupView.configuration(xpackKind)))
        assertFalse(ApiContextualAvailability.isAvailable(xpackEnd, ApiLookupView.configuration(ConfigurationScopeKind.TARGET)))

        val setFormats = requireNotNull(lookup.findByFullName("xpack.set_formats"))
        assertEquals(ApiType.DescriptionApi.ConfigurationItem(xpackKind), setFormats.type)
        assertEquals("values", setFormats.xmakeApiType)
        assertTrue(ApiContextualAvailability.isAvailable(setFormats, ApiLookupView.configuration(xpackKind)))
        assertFalse(ApiContextualAvailability.isAvailable(setFormats, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertFalse(ApiContextualAvailability.isAvailable(setFormats, ApiLookupView.configuration(ConfigurationScopeKind.TARGET)))

        val setTitle = requireNotNull(lookup.findByFullName("xpack_component.set_title"))
        assertEquals(ApiType.DescriptionApi.ConfigurationItem(componentKind), setTitle.type)

        val setKind = requireNotNull(lookup.findByFullName("target.set_kind"))
        assertFalse(ApiContextualAvailability.isAvailable(setKind, ApiLookupView.configuration(xpackKind)))

        assertEquals(1, lookup.findByName("set_menu").count { it.fullName == "task.set_menu" })
    }

    fun testUnmodelledScopeKindsAreNotSynthesizedFromSnapshot() {
        val lookup = buildProjectApiIndex(
            XMakeApis(
                projectScopeKinds = listOf("target", "platform", "language", "theme"),
                runtimeApiRegistrations = listOf(
                    XMakeRuntimeApiRegistration("platform.set_hosts", "interpreter.api_definitions", "values"),
                ),
            )
        )

        assertNull(lookup.findByFullName("platform"))
        assertNull(lookup.findByFullName("platform_end"))
        assertNull(lookup.findByFullName("platform.set_hosts"))
        assertNull(lookup.findByFullName("theme"))
    }

    private fun assertContainsNames(actualNames: Set<String>, expectedNames: Iterable<String>) {
        expectedNames.forEach { name ->
            assertTrue("$name should be available", name in actualNames)
        }
    }
}
