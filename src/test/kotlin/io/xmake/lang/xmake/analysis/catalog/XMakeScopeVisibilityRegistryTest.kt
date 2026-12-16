package io.xmake.lang.xmake.analysis.catalog

import io.xmake.lang.XMAKE_APIS_FIXTURE_V3_1_2_NAME
import io.xmake.lang.XMAKE_SCOPE_VISIBILITY_FIXTURE_NAME
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.catalog.api.DescriptionApiRegistration
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeCallClassifier
import io.xmake.lang.xmake.description.scope.toDescriptionEndKeyword
import io.xmake.lang.xmake.description.scope.toDescriptionKeyword
import io.xmake.project.language.XMakeApis
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** What each scope may call, as xmake's own interpreter answers for the xmake of
 *  [XMAKE_APIS_FIXTURE_V3_1_2_NAME]: `scripts/xmake-api-scope-probe.lua` in the test resources. */
class XMakeScopeVisibilityRegistryTest : XMakeTestCase() {

    fun testEveryScopeOffersWhatTheXmakeInterpreterAccepts() {
        val visibility = scopeVisibility()
        val lookup = lookupOf(xmakeApis())
        val scopes = setOf(ROOT) + ConfigurationScopeKind.builtins.map { it.toDescriptionKeyword() }

        assertEquals(scopes, visibility.scopes.keys)
        assertEquals(scopes - ROOT, visibility.refused.keys)
        visibility.scopes.forEach { (scope, accepted) ->
            assertTrue("$scope: both accepted and refused", accepted.intersect(visibility.refused[scope].orEmpty()).isEmpty())
            val offered = lookup.availableTopLevelCallables(scopeView(scope)).map { it.name }.toSet()

            assertEquals("$scope: offered although xmake refuses it", emptySet<String>(), offered - accepted)
            assertEquals(
                "$scope: accepted by xmake but not offered",
                accepted - leftOutOnPurpose(visibility, scope),
                offered
            )
        }
    }

    fun testRootOnlyApisAreTheOnesTheInterpreterRefuses() {
        val apis = xmakeApis()
        val rootOnly = lookupOf(apis).apiDeclarationModels()
            .filter { it.registration == DescriptionApiRegistration.PROJECT_GENERATED }
            .map { it.name }
            .toSet()

        scopeVisibility().refused.forEach { (scope, refused) ->
            val alsoRegisteredForScope = apis.descriptionScopeApis
                .filter { it.startsWith("$scope.") }
                .map { it.removePrefix("$scope.") }
                .toSet()

            assertEquals(scope, refused, rootOnly - alsoRegisteredForScope)
        }
    }

    fun testModuleNamesAreTheInterpretersBuiltinModules() {
        val moduleFamilies = xmakeApis().descriptionBuiltinModuleApis.map { it.substringBefore('.') }.toSet()

        assertEquals(scopeVisibility().modules, moduleFamilies)
    }

    /** xmake resolves these, and completion still leaves them out: modules are reached as
     *  module names; `add_subdirs` and `add_subfiles` are deprecated in the interpreter; `interp_*`
     *  are its control functions for scripts. Completion suggests entries at the root and only
     *  the matching end inside a scope, even though a mismatched end can clear the scope. */
    private fun leftOutOnPurpose(visibility: ScopeVisibility, scope: String): Set<String> = buildSet {
        addAll(visibility.modules)
        addAll(DEPRECATED_BUILTINS)
        addAll(visibility.scopes.getValue(ROOT).filter { it.startsWith("interp_") })
        addAll(structuralEndNames() - "${scope}_end")
        if (scope != ROOT) addAll(DescriptionScopeCallClassifier.structuralEntryNames)
    }

    private fun structuralEndNames(): Set<String> =
        ConfigurationScopeKind.builtins.mapTo(linkedSetOf()) { it.toDescriptionEndKeyword() } +
            DescriptionScopeCallClassifier.NAMESPACE_END_NAME

    private fun xmakeApis(): XMakeApis =
        Json.decodeFromString(File(testDataPath, XMAKE_APIS_FIXTURE_V3_1_2_NAME).readText())

    private fun lookupOf(apis: XMakeApis): ProjectApiCatalog {
        publishXMakeApis(apis)
        return project.xmakeAnalysis.catalog
    }

    private fun scopeView(scope: String): ApiLookupView =
        if (scope == ROOT) {
            ApiLookupView.DESCRIPTION_GLOBAL_ROOT
        } else {
            ApiLookupView.configuration(scopeKind(scope))
        }

    private fun scopeKind(scope: String): ConfigurationScopeKind =
        ConfigurationScopeKind.builtins.firstOrNull { it.toDescriptionKeyword() == scope }
            ?: error("unknown scope '$scope'")

    private fun scopeVisibility(): ScopeVisibility {
        val fixture = Json.parseToJsonElement(
            File(testDataPath, XMAKE_SCOPE_VISIBILITY_FIXTURE_NAME).readText()
        ) as JsonObject
        assertFalse("interpreter probe failed: ${fixture["errors"]}", "errors" in fixture)
        assertEquals("target", (fixture.getValue("root_scope_kind") as JsonPrimitive).content)
        return ScopeVisibility(
            modules = fixture.getValue("modules").toNameSet(),
            scopes = fixture.getValue("scopes").jsonObject.mapValues { (_, names) -> names.toNameSet() },
            refused = fixture.getValue("refused").jsonObject.mapValues { (_, names) -> names.toNameSet() },
        )
    }

    private fun JsonElement.toNameSet(): Set<String> =
        (this as JsonArray).map { (it as JsonPrimitive).content }.toSet()

    private class ScopeVisibility(
        val modules: Set<String>,
        val scopes: Map<String, Set<String>>,
        val refused: Map<String, Set<String>>,
    )

    companion object {
        private const val ROOT = "root"

        private val DEPRECATED_BUILTINS = listOf("add_subdirs", "add_subfiles")
    }
}
