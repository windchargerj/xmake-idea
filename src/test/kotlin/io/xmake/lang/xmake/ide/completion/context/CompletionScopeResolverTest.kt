package io.xmake.lang.xmake.ide.completion.context

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.context.DomainRoot
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationDomainType
import io.xmake.lang.xmake.ide.completion.CompletionLookupContextResolver

/**
 * Scope resolver contract for completion dispatch.
 *
 * This suite validates lookup-view selection at the caret.
 */
class CompletionScopeResolverTest : XMakeTestCase() {

    fun testInfersDescriptionGlobalScope() {
        val view = lookupViewAtCaret("set_pr<caret>oject(\"demo\")")

        assertEquals(DomainKind.DESCRIPTION, view.domain)
        assertEquals(DomainRoot.Global, view.root)
    }

    fun testInfersNamedNamespaceRootScope() {
        val view = lookupViewAtCaret(
            """
            namespace("demo")
                add_de<caret>fines("DEMO")
            namespace_end()
            """.trimIndent()
        )

        assertEquals(DomainKind.DESCRIPTION, view.domain)
        val namespaceRoot = view.root as? DomainRoot.Namespace ?: error("Expected namespace root")
        assertEquals("demo", namespaceRoot.name)
        assertEquals(listOf("demo"), namespaceRoot.identityPath)
    }

    fun testInfersDynamicNamespaceRootScope() {
        val view = lookupViewAtCaret(
            """
            local ns = "demo"
            namespace(ns)
                add_de<caret>fines("DEMO")
            namespace_end()
            """.trimIndent()
        )

        assertEquals(DomainKind.DESCRIPTION, view.domain)
        val namespaceRoot = view.root as? DomainRoot.Namespace ?: error("Expected namespace root")
        assertNull(namespaceRoot.name)
        assertTrue(namespaceRoot.identity.isNotBlank())
        assertEquals(listOf(namespaceRoot.identity), namespaceRoot.identityPath)
    }

    fun testInfersConfigurationScopesForStructuralDomains() {
        assertConfigurationScope(
            ConfigurationDomainType.TARGET,
            """
            target("demo")
                set_ki<caret>nd("binary")
            target_end()
            """.trimIndent()
        )
        assertConfigurationScope(
            ConfigurationDomainType.OPTION,
            """
            option("feature")
                set_def<caret>ault(false)
            option_end()
            """.trimIndent()
        )
        assertConfigurationScope(
            ConfigurationDomainType.PACKAGE,
            """
            package("zlib")
                set_ur<caret>ls("https://zlib.net")
            package_end()
            """.trimIndent()
        )
    }

    fun testInfersScriptScopeForBlankHookBodyCaret() {
        val view = lookupViewAtCaret(
            """
            target("demo")
                on_load(function (target)
                    <caret>
                end)
            target_end()
            """.trimIndent()
        )

        assertEquals(DomainKind.SCRIPT, view.domain)
    }

    fun testInfersScriptScopeForMemberReceiverCaret() {
        val view = lookupViewAtCaret(
            """
            target("demo")
                on_load(function (target)
                    target:<caret>
                end)
            target_end()
            """.trimIndent()
        )

        assertEquals(DomainKind.SCRIPT, view.domain)
    }

    private fun assertConfigurationScope(expectedType: ConfigurationDomainType, code: String) {
        val view = lookupViewAtCaret(code)

        assertEquals(DomainKind.CONFIGURATION, view.domain)
        assertEquals(expectedType, view.configurationType)
    }

    private fun lookupViewAtCaret(code: String): ApiLookupView {
        var result: ApiLookupView? = null
        this.code { code }.editor {
            result = CompletionLookupContextResolver.inferLookupView(xmakeFile, caretOffset)
        }
        return requireNotNull(result)
    }
}
