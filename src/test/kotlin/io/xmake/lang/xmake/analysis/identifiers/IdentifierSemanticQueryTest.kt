package io.xmake.lang.xmake.analysis.identifiers

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.names.classification.ScopeCallKind
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind

class IdentifierSemanticQueryTest : XMakeTestCase() {

    fun testAValidIdentifierKeepsItsClassificationAndReportsNothing() {
        val identifier = identifierAtCaret("tar<caret>get(\"demo\")")

        val view = requireNotNull(IdentifierSemanticQuery.view(identifier))

        assertTrue(view.diagnostics.isEmpty())
        assertEquals(
            ScopeCallKind.CONFIGURATION_DOMAIN_ENTRY,
            view.classification,
        )
    }

    fun testAnUnresolvedIdentifierReportsOneDiagnosticAndLosesItsClassification() {
        val identifier = identifierAtCaret("missing_<caret>api()")

        val view = requireNotNull(IdentifierSemanticQuery.view(identifier))

        assertEquals(XMakeDiagnosticKind.UNRESOLVED_FUNCTION, view.diagnostics.single().kind)
        assertEquals(null, view.classification)
    }

    fun testApiReloadUpdatesValidationAndReferenceWithoutEditingTheCall() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    set_<caret>project("demo")
                end)
            target_end()
            """.trimIndent()
        )
        val before = requireNotNull(IdentifierSemanticQuery.view(identifier))
        assertEquals(XMakeDiagnosticKind.VALIDATION_ERROR, before.diagnostics.single().kind)
        assertNull(before.classification)
        assertNull(IdentifierReferenceQuery.resolve(identifier))

        publishXMakeApis(recordedApis { it.copy(scriptBuiltinApis = it.scriptBuiltinApis + "set_project") })

        val after = requireNotNull(IdentifierSemanticQuery.view(identifier))
        assertTrue(after.diagnostics.isEmpty())
        assertEquals(XMakeCallKind.SCRIPT_BUILTIN_FUNCTION_CALL, after.classification)
        assertNotNull(IdentifierReferenceQuery.resolve(identifier))
    }
}
