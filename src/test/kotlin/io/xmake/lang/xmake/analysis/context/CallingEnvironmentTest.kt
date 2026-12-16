package io.xmake.lang.xmake.analysis.context

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.query.IdentifierSemanticQuery
import io.xmake.lang.xmake.analysis.symbol.visible.resolution.luaEnvironment
import io.xmake.lang.xmake.catalog.api.DomainKind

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
        assertNull(project.xmakeApi.findUnqualifiedApi(call.name, view))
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
        assertEquals(setOf(DomainKind.SCRIPT, DomainKind.CONFIGURATION), view.possibleScopes.map { it.domain }.toSet())
        assertTrue(view.hasScriptScope)
        assertNotNull(view.luaEnvironment)
        assertNull(view.commonDescriptionApiScopeKind)
        assertNotNull(project.xmakeApi.findUnqualifiedApi(call.name, view))
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics.isEmpty())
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
        assertNull(project.xmakeApi.findUnqualifiedApi(call.name, view))
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(call)).diagnostics.isEmpty())
        assertTrue(project.xmakeApi.availableTopLevelCallables(view.forCompletion()).any { it.name == call.name })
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
