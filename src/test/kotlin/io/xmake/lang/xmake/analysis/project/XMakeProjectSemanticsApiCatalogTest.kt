package io.xmake.lang.xmake.analysis.project

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.project.language.XMakeApis

class XMakeProjectSemanticsApiCatalogTest : XMakeTestCase() {

    fun testFacadeLookupRefreshesAfterApiReload() {
        publishXMakeApis(XMakeApis(
            descriptionBuiltinApis = listOf("fresh_global")
        ))

        assertNotNull(project.xmakeApi.findUnqualifiedApi("fresh_global", ApiLookupView.DESCRIPTION_GLOBAL_ROOT))
    }

    fun testApiDeclarationModelsRefreshAfterApiReload() {
        val api = project.xmakeApi
        assertTrue(api.apiDeclarationModels().any { it.fullName == "set_project" })

        publishXMakeApis(XMakeApis(
            descriptionBuiltinApis = listOf("fresh_global")
        ))

        val refreshedNames = api.apiDeclarationModels().mapTo(mutableSetOf(), ApiModel::fullName)
        assertTrue("fresh API should be visible after reload", "fresh_global" in refreshedNames)
        assertFalse("old API should not remain after reload", "set_project" in refreshedNames)
    }

    fun testConfigurationItemsCarryTheirDomain() {
        val api = project.xmakeApi

        assertEquals(
            ConfigurationDomainType.PACKAGE,
            api.modelByFullName("package.set_homepage").configurationDomainType
        )
        assertEquals(ConfigurationDomainType.RULE, api.modelByFullName("rule.add_deps").configurationDomainType)
    }

    fun testDerivesReceiversFromScriptInstanceApiSurface() {
        val expected = setOf("target", "option", "rule", "package", "toolchain")
        val semantics: XMakeProjectSemantics = project.xmakeApi

        val actual = semantics.instanceTypes().map { it.value }.toSet()

        assertEquals(expected, actual)
        expected.forEach { name ->
            assertTrue(name in actual)
        }
        assertFalse("task" in actual)
        assertFalse("component" in actual)
        assertFalse("path" in actual)
    }

    private fun XMakeProjectSemantics.modelByFullName(fullName: String): ApiModel =
        apiDeclarationModels().single { it.fullName == fullName }
}
