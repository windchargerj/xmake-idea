package io.xmake.lang.xmake.analysis.project

import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.project.language.XMakeApis

class ProjectApiCatalogTest : XMakeTestCase() {

    fun testFacadeLookupRefreshesAfterApiReload() {
        val api = project.xmakeAnalysis.names
        val root = ApiLookupView.DESCRIPTION_GLOBAL_ROOT
        assertNotNull(api.findUnqualifiedApi("set_project", root))
        assertNull(api.findUnqualifiedApi("fresh_global", root))
        publishXMakeApis(XMakeApis(
            descriptionBuiltinApis = listOf("fresh_global")
        ))

        assertEquals("fresh_global", api.findUnqualifiedApi("fresh_global", root)?.fullName)
        assertNull(api.findUnqualifiedApi("set_project", root))
    }

    fun testApiDeclarationModelsRefreshAfterApiReload() {
        val api = project.xmakeAnalysis.catalog
        assertTrue(api.apiDeclarationModels().any { it.fullName == "set_project" })

        publishXMakeApis(XMakeApis(
            descriptionBuiltinApis = listOf("fresh_global")
        ))

        val refreshedNames = api.apiDeclarationModels().mapTo(mutableSetOf(), ApiModel::fullName)
        assertTrue("fresh API should be visible after reload", "fresh_global" in refreshedNames)
        assertFalse("old API should not remain after reload", "set_project" in refreshedNames)
    }

    fun testConfigurationItemsCarryTheirDomain() {
        val api = project.xmakeAnalysis.catalog

        assertEquals(
            ConfigurationScopeKind.PACKAGE,
            api.modelByFullName("package.set_homepage").configurationScopeKind
        )
        assertEquals(ConfigurationScopeKind.RULE, api.modelByFullName("rule.add_deps").configurationScopeKind)
    }

    fun testDerivesReceiversFromScriptInstanceApiSurface() {
        val expected = setOf("target", "option", "rule", "package", "toolchain")
        val semantics = project.xmakeAnalysis.catalog

        val actual = semantics.instanceTypes().map { it.value }.toSet()

        assertEquals(expected, actual)
    }

    private fun ProjectApiCatalog.modelByFullName(fullName: String): ApiModel =
        apiDeclarationModels().single { it.fullName == fullName }
}
