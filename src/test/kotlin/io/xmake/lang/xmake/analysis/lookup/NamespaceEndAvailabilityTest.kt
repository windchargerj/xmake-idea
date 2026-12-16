package io.xmake.lang.xmake.analysis.lookup

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.identifiers.IdentifierSemanticQuery
import io.xmake.lang.xmake.analysis.lookup.ApiContextualAvailability.Availability
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.scopes.LookupContext

class NamespaceEndAvailabilityTest : XMakeTestCase() {

    fun testUnknownNamespaceDoesNotProduceAnUnavailableApiError() {
        val entries = (1..40).joinToString("\n") { """if enabled($it) then namespace("n$it") end""" }
        val end = identifierAtCaret("$entries\nnamespace_e<caret>nd()")
        val diagnostics = requireNotNull(IdentifierSemanticQuery.view(end)).diagnostics
        assertTrue(diagnostics.toString(), diagnostics.isEmpty())

        val context = LookupContext.forIdentifier(end)
        val catalog = project.xmakeAnalysis.catalog
        val api = catalog.findByName("namespace_end").single()
        assertEquals(Availability.UNKNOWN, ApiContextualAvailability.availabilityOf(api, context))
        assertFalse(ApiContextualAvailability.isAvailable(api, context))
        assertFalse("global root" in ApiContextualAvailability.describeContext(context))
        assertTrue(ApiContextualAvailability.isAvailable(catalog.findByName("set_project").single(), context))
        val targetEnd = catalog.findByName("target_end").single()
        assertEquals(Availability.UNAVAILABLE, ApiContextualAvailability.availabilityOf(targetEnd, context))
    }

    fun testPossibleNamespaceAllowsItsEndButGlobalRootRejectsIt() {
        val possible = identifierAtCaret(
            """
            if enabled() then namespace("tools") end
            namespace_e<caret>nd()
            """.trimIndent()
        )
        val api = project.xmakeAnalysis.catalog.findByName("namespace_end").single()
        assertTrue(ApiContextualAvailability.isAvailable(api, LookupContext.forIdentifier(possible)))
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(possible)).diagnostics.isEmpty())

        val global = identifierAtCaret("namespace_e<caret>nd()")
        val atGlobalRoot = ApiContextualAvailability.availabilityOf(api, LookupContext.forIdentifier(global))
        assertEquals(Availability.UNAVAILABLE, atGlobalRoot)
        assertTrue(requireNotNull(IdentifierSemanticQuery.view(global)).diagnostics.any { "Unmatched" in it.message })
    }
}
