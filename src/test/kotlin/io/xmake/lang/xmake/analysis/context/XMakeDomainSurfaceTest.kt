package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.description.scope.DescriptionScopeIssue

/**
 * Xmake domain-surface smoke matrix: the six structural configuration domains,
 * namespace nesting, and script blocks — each asserted by the domain region the
 * interpreter projects at the caret plus absence of scope issues.
 */
class XMakeDomainSurfaceTest : XMakeTestCase() {

    private fun assertConfigurationDomain(keyword: String, expectedType: ConfigurationDomainType) {
        val identifier = identifierAtCaret(
            """
            $keyword("surface")
                set_<caret>kind("surface-value")
            ${keyword}_end()
            """.trimIndent()
        )

        val state = PsiDomainContextQuery.stateAt(identifier)
        assertEquals(keyword, DomainKind.CONFIGURATION, state.domain)
        assertEquals(keyword, expectedType, state.configurationType)
        assertNoScopeIssues(identifier, keyword)
    }

    fun testTargetDomainProjectsConfigurationRegion() =
        assertConfigurationDomain("target", ConfigurationDomainType.TARGET)

    fun testOptionDomainProjectsConfigurationRegion() =
        assertConfigurationDomain("option", ConfigurationDomainType.OPTION)

    fun testPackageDomainProjectsConfigurationRegion() =
        assertConfigurationDomain("package", ConfigurationDomainType.PACKAGE)

    fun testRuleDomainProjectsConfigurationRegion() =
        assertConfigurationDomain("rule", ConfigurationDomainType.RULE)

    fun testTaskDomainProjectsConfigurationRegion() =
        assertConfigurationDomain("task", ConfigurationDomainType.TASK)

    fun testToolchainDomainProjectsConfigurationRegion() =
        assertConfigurationDomain("toolchain", ConfigurationDomainType.TOOLCHAIN)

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

        val state = PsiDomainContextQuery.stateAt(identifier)
        assertEquals(DomainKind.CONFIGURATION, state.domain)
        assertTrue(
            "expected namespace root, got ${state.root}",
            state.root is DomainRoot.Namespace,
        )
        assertNoScopeIssues(identifier, "namespace")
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

        val state = PsiDomainContextQuery.stateAt(identifier)
        assertEquals("on_load body", DomainKind.SCRIPT, state.domain)
        assertNoScopeIssues(identifier, "on_load")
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
                PsiDomainContextQuery.stateAt(identifier).domain,
            )
            assertNoScopeIssues(identifier, hook)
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

        val state = PsiDomainContextQuery.stateAt(identifier)
        assertEquals(DomainKind.DESCRIPTION, state.domain)
        assertEquals(DomainRoot.Global, state.root)
        assertNoScopeIssues(identifier, "description")
    }

    private fun assertNoScopeIssues(identifier: LuaIdentifier, label: String) {
        val issues = PsiDomainContextQuery.stateAt(identifier).issues
        val messages = issues.map(DescriptionScopeIssue::message)
        assertTrue(
            "$label expected no scope issues, got $messages",
            issues.none { it.message.contains("Unmatched") },
        )
    }
}
