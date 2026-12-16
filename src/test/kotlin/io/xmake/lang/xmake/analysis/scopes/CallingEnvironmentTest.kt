package io.xmake.lang.xmake.analysis.scopes

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.identifiers.IdentifierSemanticQuery
import io.xmake.lang.xmake.analysis.names.luaEnvironment
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.scopes.model.ExecutionScope
import io.xmake.lang.xmake.catalog.api.DomainKind
import io.xmake.lang.xmake.description.scope.ConfigurationScopeKind

class CallingEnvironmentTest : XMakeTestCase() {

    fun testDirectHookStillRequiresAReceiverForInstanceMethods() {
        val call = identifierAtCaret(
            """
            target("demo")
            on_load(function (target)
                local value = na<caret>me()
            end)
            target_end()
            """.trimIndent()
        )
        val view = LookupContext.forIdentifier(call)
        assertEquals(ApiLookupView.SCRIPT_GLOBAL_ROOT, view)
        assertTrue(view.hasScriptScope)
        assertNull(view.luaEnvironment)
        assertNull(project.xmakeAnalysis.names.findUnqualifiedApi(call.name, view))
        val diagnostic = requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics.single()
        assertEquals(XMakeDiagnosticKind.UNRESOLVED_FUNCTION, diagnostic.kind)
    }

    fun testScriptAndTargetCallersKeepBothEnvironments() {
        val call = identifierAtCaret(
            """
            local function shared()
                set_ki<caret>nd("binary")
            end
            target("demo")
            shared()
            on_load(shared)
            """.trimIndent()
        )
        val view = LookupContext.forIdentifier(call)
        assertTrue(view is ApiLookupView.Callers)
        assertEquals(ExecutionScope.Script(), view.primary)
        assertEquals(setOf(DomainKind.SCRIPT, DomainKind.CONFIGURATION), view.possibleScopes.map { it.domain }.toSet())
        assertTrue(view.hasScriptScope)
        assertNotNull(view.luaEnvironment)
        assertNull(view.commonDescriptionApiScopeKind)
        assertNotNull(project.xmakeAnalysis.names.findUnqualifiedApi(call.name, view))
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics.isEmpty())
    }

    fun testRecursiveFunctionKeepsItsSingleCallerDistinctFromDirectExecution() {
        val call = identifierAtCaret(
            """
            local function configure()
                set_ki<caret>nd("binary")
                configure()
            end
            target("demo")
            configure()
            """.trimIndent()
        )
        val target = ExecutionScope.Configuration(setOf(ConfigurationScopeKind.TARGET))
        val view = LookupContext.forIdentifier(call)
        assertEquals(ApiLookupView.Callers(listOf(target)), view)
        assertEquals(view, LookupContext.at(call))
        assertEquals(view, call.domainState().lookupView)
    }

    fun testUnreachableCallerPropagatesUncertaintyEvenWithAnotherKnownCaller() {
        val call = identifierAtCaret(
            """
            local function shared()
                set_ki<caret>nd("binary")
            end
            local function unused()
                shared()
            end
            target("demo")
            shared()
            """.trimIndent()
        )
        val view = LookupContext.forIdentifier(call)
        assertEquals(ApiLookupView.UnknownCallers(ExecutionScope.Description()), view)
        assertTrue(view.possibleScopes.isEmpty())
        assertEquals(ApiLookupView.DESCRIPTION_GLOBAL_ROOT, view.forCompletion())
    }

    fun testUnknownCallersDoNotResolveAgainstTheDefinition() {
        val call = identifierAtCaret(
            """
            target("demo")
            local function unused()
                set_ki<caret>nd("binary")
            end
            """.trimIndent()
        )
        val view = LookupContext.forIdentifier(call)
        assertTrue(view is ApiLookupView.UnknownCallers)
        assertFalse(view.allScopes { it.isConfiguration })
        assertNull(view.commonDescriptionApiScopeKind)
        assertNull(project.xmakeAnalysis.names.findUnqualifiedApi(call.name, view))
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics.isEmpty())
        assertTrue(project.xmakeAnalysis.catalog.availableTopLevelCallables(view.forCompletion()).any { it.name == call.name })
    }

    fun testUnknownCallersStillGetArgumentValuesAtTheDefinition() {
        code {
            """
            target("demo")
            local function unused()
                set_kind("<caret>")
            end
            """.trimIndent()
        }.completion {
            shows("binary", "static", "shared", "phony")
        }
    }
}
