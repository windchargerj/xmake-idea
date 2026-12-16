package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.scopes.model.DomainRoot
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue

/**
 * Xmake domain-surface smoke matrix: the six structural configuration domains,
 * namespace nesting, and script blocks — each asserted by the domain region the
 * interpreter projects at the caret plus absence of scope issues.
 */
class XMakeDomainSurfaceTest : XMakeTestCase() {

    private fun assertConfigurationDomain(keyword: String, expectedKind: ConfigurationScopeKind) {
        val identifier = identifierAtCaret(
            """
            $keyword("surface")
                set_<caret>kind("surface-value")
            ${keyword}_end()
            """.trimIndent()
        )

        val state = identifier.domainState()
        assertEquals(keyword, DomainKind.CONFIGURATION, state.primaryScope.domain)
        assertEquals(keyword, expectedKind, state.primaryScope.configurationScopeKind)
        assertNoScopeIssues(keyword)
    }

    fun testTargetDomainProjectsConfigurationRegion() =
        assertConfigurationDomain("target", ConfigurationScopeKind.TARGET)

    fun testOptionDomainProjectsConfigurationRegion() =
        assertConfigurationDomain("option", ConfigurationScopeKind.OPTION)

    fun testPackageDomainProjectsConfigurationRegion() =
        assertConfigurationDomain("package", ConfigurationScopeKind.PACKAGE)

    fun testRuleDomainProjectsConfigurationRegion() =
        assertConfigurationDomain("rule", ConfigurationScopeKind.RULE)

    fun testTaskDomainProjectsConfigurationRegion() =
        assertConfigurationDomain("task", ConfigurationScopeKind.TASK)

    fun testToolchainDomainProjectsConfigurationRegion() =
        assertConfigurationDomain("toolchain", ConfigurationScopeKind.TOOLCHAIN)

    fun testNamespaceNestingProjectsNamespaceRoot() {
        val identifier = identifierAtCaret(
            """
            namespace("outer")
                target("inner.target")
                    set_k<caret>ind("phony")
                target_end()
            namespace_end()
            """.trimIndent()
        )

        val state = identifier.domainState()
        assertEquals(DomainKind.CONFIGURATION, state.primaryScope.domain)
        assertTrue(
            "expected namespace root, got ${state.primaryScope.root}",
            state.primaryScope.root is DomainRoot.Namespace,
        )
        assertNoScopeIssues("namespace")
    }

    fun testScriptBlockBodyProjectsScriptDomain() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    print(target:na<caret>me())
                end)
            target_end()
            """.trimIndent()
        )

        val state = identifier.domainState()
        assertEquals("on_load body", DomainKind.SCRIPT, state.primaryScope.domain)
        assertNoScopeIssues("on_load")
    }

    fun testBeforeAndAfterScriptVariantsProjectScriptDomain() {
        listOf("before_build", "after_build", "before_link", "after_link", "on_config").forEach { hook ->
            val identifier = identifierAtCaret(
                """
                target("demo")
                    $hook(function (target)
                        print(t<caret>arget)
                    end)
                target_end()
                """.trimIndent()
            )

            assertEquals(
                "$hook body",
                DomainKind.SCRIPT,
                identifier.domainState().primaryScope.domain,
            )
            assertNoScopeIssues(hook)
        }
    }

    fun testDescriptionTopLevelStaysGlobalDescription() {
        val identifier = identifierAtCaret(
            """
            set_pro<caret>ject("surface")
            target("demo")
                set_kind("binary")
            target_end()
            """.trimIndent()
        )

        val state = identifier.domainState()
        assertEquals(DomainKind.DESCRIPTION, state.primaryScope.domain)
        assertEquals(DomainRoot.Global, state.primaryScope.root)
        assertNoScopeIssues("description")
    }

    private fun assertNoScopeIssues(label: String) {
        val issues = myFixture.file.xmakeScopes().issues
        val messages = issues.map(DescriptionScopeIssue::message)
        assertTrue(
            "$label expected no scope issues, got $messages",
            issues.isEmpty(),
        )
    }
}
