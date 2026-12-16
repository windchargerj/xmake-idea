package io.xmake.lang.xmake.analysis.project

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.catalog.ProjectApiCatalog
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.names.VisibleSymbolResolver
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.project.language.XMakeApis

class ProjectApiCatalogTest : XMakeTestCase() {

    fun testBuiltinNameLookupRefreshesAfterApiReload() {
        val place = identifierAtCaret("pr<caret>obe()")
        val root = ApiLookupView.DESCRIPTION_GLOBAL_ROOT
        assertNotNull(VisibleSymbolResolver.find(place, "set_project", context = root))
        assertNull(VisibleSymbolResolver.find(place, "fresh_global", context = root))
        publishXMakeApis(XMakeApis(
            descriptionBuiltinApis = listOf("fresh_global")
        ))

        val fresh = VisibleSymbolResolver.find(place, "fresh_global", context = root) as VisibleSymbol.BuiltinApi
        assertEquals("fresh_global", fresh.api.fullName)
        assertNull(VisibleSymbolResolver.find(place, "set_project", context = root))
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
