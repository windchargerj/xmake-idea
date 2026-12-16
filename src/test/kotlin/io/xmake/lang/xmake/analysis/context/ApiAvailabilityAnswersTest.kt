package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.DomainRoot

import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.analysis.lookup.ExecutionScope
import io.xmake.lang.xmake.catalog.buildProjectApiIndex
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.project.language.XMakeApis
import io.xmake.project.language.XMakeRuntimeApiRegistration
import junit.framework.TestCase

/** The availability answers for one API of every family: where a call to it is accepted, and
 *  the places the rejection message offers. Judgment and message answer from the same table. */
class ApiAvailabilityAnswersTest : TestCase() {

    fun testNamespaceEndAnswersTheNamespaceRootOnly() {
        val namespaceEnd = named("namespace_end")

        assertTrue(isAvailable(namespaceEnd, namespaceRoot()))
        assertFalse(isAvailable(namespaceEnd, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertFalse(isAvailable(namespaceEnd, ApiLookupView.configuration(ConfigurationDomainType.TARGET)))
        assertFalse(isAvailable(namespaceEnd, ApiLookupView.SCRIPT_GLOBAL_ROOT))
        assertEquals(
            listOf("description domain (namespace root)"),
            places(namespaceEnd),
        )
    }

    fun testNamespaceEntryAnswersEverywhereInTheDescription() {
        val namespace = named("namespace")

        assertTrue(isAvailable(namespace, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertTrue(isAvailable(namespace, namespaceRoot()))
        assertFalse(isAvailable(namespace, ApiLookupView.configuration(ConfigurationDomainType.TARGET)))
        assertEquals(
            listOf("description domain"),
            places(namespace),
        )
    }

    fun testInterpreterRootInterfaceAnswersTheDescriptionAndEveryConfigurationDomain() {
        val includes = buildProjectApiIndex(XMakeApis(descriptionBuiltinApis = listOf("includes")))
            .findByFullName("includes").let(::requireNotNull)

        assertTrue(isAvailable(includes, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertTrue(isAvailable(includes, namespaceRoot()))
        assertTrue(isAvailable(includes, ApiLookupView.configuration(ConfigurationDomainType.TARGET)))
        assertTrue(isAvailable(includes, ApiLookupView.configuration(ConfigurationDomainType.PACKAGE)))
        assertTrue(isAvailable(includes, ApiLookupView.configuration(ConfigurationDomainType.Custom("platform"))))
        assertFalse(isAvailable(includes, ApiLookupView.SCRIPT_GLOBAL_ROOT))
        assertEquals(
            listOf(
                "description domain",
                "configuration domain (all types)",
            ),
            places(includes),
        )
    }

    fun testGeneratedRootInterfaceAnswersTheDescriptionOnly() {
        val setProject = buildProjectApiIndex(
            XMakeApis(
                descriptionBuiltinApis = listOf("set_project"),
                runtimeApiRegistrations = listOf(
                    XMakeRuntimeApiRegistration(name = "set_project", provider = "project.apis", apiType = "values"),
                ),
            )
        ).findByFullName("set_project").let(::requireNotNull)

        assertTrue(isAvailable(setProject, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertTrue(isAvailable(setProject, namespaceRoot()))
        assertFalse(isAvailable(setProject, ApiLookupView.configuration(ConfigurationDomainType.TARGET)))
        assertEquals(
            listOf("description domain"),
            places(setProject),
        )
    }

    fun testTargetItemAnswersTheDescriptionAndItsOwnConfigurationDomain() {
        val setKind = buildProjectApiIndex(XMakeApis(descriptionScopeApis = listOf("target.set_kind")))
            .findByName("set_kind").first()

        assertTrue(isAvailable(setKind, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertTrue(isAvailable(setKind, namespaceRoot()))
        assertTrue(isAvailable(setKind, ApiLookupView.configuration(ConfigurationDomainType.TARGET)))
        assertFalse(isAvailable(setKind, ApiLookupView.configuration(ConfigurationDomainType.OPTION)))
        assertFalse(isAvailable(setKind, ApiLookupView.SCRIPT_GLOBAL_ROOT))
        assertEquals(
            listOf(
                "description domain",
                "configuration domain (target)",
            ),
            places(setKind),
        )
    }

    fun testForeignScopeItemAnswersItsOwnConfigurationDomainOnly() {
        val setShowmenu = buildProjectApiIndex(XMakeApis(descriptionScopeApis = listOf("option.set_showmenu")))
            .findByName("set_showmenu").first()

        assertFalse(isAvailable(setShowmenu, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertFalse(isAvailable(setShowmenu, namespaceRoot()))
        assertFalse(isAvailable(setShowmenu, ApiLookupView.configuration(ConfigurationDomainType.TARGET)))
        assertTrue(isAvailable(setShowmenu, ApiLookupView.configuration(ConfigurationDomainType.OPTION)))
        assertEquals(
            listOf("configuration domain (option)"),
            places(setShowmenu),
        )
    }

    fun testScopeEndAnswersItsOwnConfigurationDomainOnly() {
        val targetEnd = named("target_end")

        assertFalse(isAvailable(targetEnd, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertTrue(isAvailable(targetEnd, ApiLookupView.configuration(ConfigurationDomainType.TARGET)))
        assertFalse(isAvailable(targetEnd, ApiLookupView.configuration(ConfigurationDomainType.OPTION)))
        assertEquals(
            listOf("configuration domain (target)"),
            places(targetEnd),
        )
    }

    fun testDeprecatedRootAliasAnswersTheDescriptionAndEveryConfigurationDomain() {
        val addSubdirs = named("add_subdirs")

        assertTrue(isAvailable(addSubdirs, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertTrue(isAvailable(addSubdirs, namespaceRoot()))
        assertTrue(isAvailable(addSubdirs, ApiLookupView.configuration(ConfigurationDomainType.TARGET)))
        assertTrue(isAvailable(addSubdirs, ApiLookupView.configuration(ConfigurationDomainType.OPTION)))
        assertFalse(isAvailable(addSubdirs, ApiLookupView.SCRIPT_GLOBAL_ROOT))
        assertEquals(
            listOf(
                "description domain",
                "configuration domain (all types)",
            ),
            places(addSubdirs),
        )
    }

    fun testDescriptionModuleApiAnswersTheDescriptionAndEveryConfigurationDomain() {
        val utils = buildProjectApiIndex(XMakeApis(descriptionBuiltinModuleApis = listOf("utils")))
            .findByFullName("utils").let(::requireNotNull)

        assertTrue(isAvailable(utils, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
        assertTrue(isAvailable(utils, namespaceRoot()))
        assertTrue(isAvailable(utils, ApiLookupView.configuration(ConfigurationDomainType.TARGET)))
        assertTrue(isAvailable(utils, ApiLookupView.configuration(ConfigurationDomainType.PACKAGE)))
        assertEquals(
            listOf(
                "description domain",
                "configuration domain (all types)",
            ),
            places(utils),
        )
    }

    fun testScriptApisAnswerTheScriptDomainOnly() {
        val lookup = buildProjectApiIndex(
            XMakeApis(
                scriptBuiltinApis = listOf("ipairs"),
                scriptBuiltinModuleApis = listOf("os"),
                scriptExtensionModuleApis = listOf("myext.mod"),
                scriptInstanceApis = listOf("io"),
            )
        )

        listOf("ipairs", "os", "mod", "io").forEach { name ->
            val api = requireNotNull(lookup.findByName(name).firstOrNull()) { name }
            assertFalse("$name in the description", isAvailable(api, ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
            assertFalse(
                "$name in a configuration domain",
                isAvailable(api, ApiLookupView.configuration(ConfigurationDomainType.TARGET)),
            )
            assertTrue("$name in the script domain", isAvailable(api, ApiLookupView.SCRIPT_GLOBAL_ROOT))
            assertEquals("$name places", listOf("script domain"), places(api))
        }
    }

    private fun named(fullName: String): ApiModel =
        requireNotNull(buildProjectApiIndex(XMakeApis()).findByFullName(fullName)) { fullName }

    private fun namespaceRoot() = ApiLookupView.Direct(ExecutionScope.Description(DomainRoot.Namespace(null)))

    private fun isAvailable(api: ApiModel, context: ApiLookupView) =
        ApiContextualAvailability.isAvailable(api, context)

    private fun places(api: ApiModel) = ApiContextualAvailability.describeAvailabilities(listOf(api))
}
