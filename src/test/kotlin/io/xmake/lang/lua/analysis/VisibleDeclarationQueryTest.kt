package io.xmake.lang.lua.analysis

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.IdentifierDeclarationKind
import kotlin.text.contains

class VisibleDeclarationQueryTest : XMakeTestCase() {

    fun testVisibleLocalCompletionDeclarationsMapNamesAndKinds() {
        val identifier = identifierAtCaret(
            """
            global_value = 1
            target("demo")
                on_load(function (target)
                    local function make_value(source)
                        local local_value = 2
                        local copy = local_<caret>value
                    end
                end)
            target_end()
            """.trimIndent()
        )

        val declarations = VisibleDeclarationQuery.visibleDeclarations(identifier, identifier.textOffset)
            .associate { it.name to it.kind }

        assertEquals(
            mapOf(
                "local_value" to IdentifierDeclarationKind.LOCAL_VARIABLE,
                "source" to IdentifierDeclarationKind.PARAMETER,
                "make_value" to IdentifierDeclarationKind.FUNCTION,
                "target" to IdentifierDeclarationKind.PARAMETER,
                "global_value" to IdentifierDeclarationKind.LOCAL_VARIABLE
            ),
            declarations
        )
    }

    fun testVisibleLocalCompletionDeclarationsSkipCurrentLocalInitializerDeclaration() {
        val identifier = identifierAtCaret(
            """
            local valid = 1
            local value = va<caret>
            """.trimIndent()
        )

        val names = VisibleDeclarationQuery.visibleDeclarations(identifier, identifier.textOffset)
            .map { it.name }

        assertTrue(names.contains("valid"))
        assertFalse(names.contains("value"))
    }
}
