package io.xmake.lang.lua.analysis

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.IdentifierDeclarationKind

class IdentifierDeclarationQueryTest : XMakeTestCase() {

    fun testParameterMapsToDeclarationSemantics() {
        assertDeclarationSemantics(
            """
            local function greet(na<caret>me)
            end
            """.trimIndent(),
            IdentifierDeclarationKind.PARAMETER
        )
    }

    fun testLocalVariableMapsToDeclarationSemantics() {
        assertDeclarationSemantics(
            """
            local va<caret>lue = 1
            """.trimIndent(),
            IdentifierDeclarationKind.LOCAL_VARIABLE
        )
    }

    fun testFunctionDeclarationMapsToDeclarationSemantics() {
        assertDeclarationSemantics(
            """
            local function gre<caret>et()
            end
            """.trimIndent(),
            IdentifierDeclarationKind.FUNCTION
        )
    }

    fun testLabelMapsToDeclarationSemantics() {
        assertDeclarationSemantics(
            """
            goto done
            ::do<caret>ne::
            """.trimIndent(),
            IdentifierDeclarationKind.LABEL
        )
    }

    fun testNonDeclarationUseMapsToUnknownDeclarationSemantics() {
        assertDeclarationSemantics(
            """
            local value = 1
            local copy = va<caret>lue
            """.trimIndent(),
            IdentifierDeclarationKind.UNKNOWN
        )
    }

    private fun assertDeclarationSemantics(
        code: String,
        expectedKind: IdentifierDeclarationKind
    ) {
        val identifier = identifierAtCaret(code)

        val semantics = IdentifierDeclarationQuery.semantics(identifier)

        assertEquals(expectedKind, semantics.kind)
        assertEquals(expectedKind != IdentifierDeclarationKind.UNKNOWN, semantics.isDeclarationOwner)
    }
}
