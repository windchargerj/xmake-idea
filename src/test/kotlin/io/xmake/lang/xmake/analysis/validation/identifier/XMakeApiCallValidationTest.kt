package io.xmake.lang.xmake.analysis.validation.identifier

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.analysis.identifiers.IdentifierSemanticQuery
import io.xmake.lang.xmake.analysis.names.classification.LuaIdentifierKind
import io.xmake.lang.xmake.analysis.names.classification.XMakeCallKind

class XMakeApiCallValidationTest : XMakeTestCase() {

    fun testIncludesAfterOpenOptionScopeUsesRuntimeVisibleRootFallback() {
        val identifier = identifierAtCaret(
            """
            option("demo")
                set_default(false)
                incl<caret>udes("child")
            option_end()
            """.trimIndent()
        )

        assertTrue(requireNotNull(IdentifierSemanticQuery.view(identifier)).diagnostics.isEmpty())
    }

    fun testSetProjectAfterOpenOptionScopeStaysRootOnly() {
        val identifier = identifierAtCaret(
            """
            option("demo")
                set_default(false)
                set_<caret>project("demo")
            option_end()
            """.trimIndent()
        )

        val issue = requireNotNull(IdentifierSemanticQuery.view(identifier)).diagnostics.single()
        assertEquals(XMakeDiagnosticKind.VALIDATION_ERROR, issue.kind)
        assertTrue(issue.message.contains("API 'set_project' is not available"))
    }

    fun testARestrictedNameUsesTheBindingAtTheCallSite() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    set_<caret>project("demo")
                end)
            target_end()
            """.trimIndent()
        )
        val issue = requireNotNull(IdentifierSemanticQuery.view(identifier)).diagnostics.single()
        assertEquals(XMakeDiagnosticKind.VALIDATION_ERROR, issue.kind)
        assertTrue(issue.message.contains("set_project"))

        val local = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    local function set_project(name) end
                    set_<caret>project("demo")
                end)
            target_end()
            """.trimIndent()
        )
        val view = requireNotNull(IdentifierSemanticQuery.view(local))
        assertEquals(LuaIdentifierKind.FUNCTION_CALL, view.classification)
        assertTrue(view.diagnostics.isEmpty())
    }

    fun testImportedCallableShadowsTheRestrictedApi() {
        myFixture.addFileToProject("modules/helpers.lua", "function set_project(name) end")
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("modules.helpers.set_project")
                    set_<caret>project("demo")
                end)
            target_end()
            """.trimIndent()
        )
        val view = requireNotNull(IdentifierSemanticQuery.view(identifier))
        assertEquals(XMakeCallKind.FUNCTION_CALL, view.classification)
        assertTrue(view.diagnostics.isEmpty())
    }
}
