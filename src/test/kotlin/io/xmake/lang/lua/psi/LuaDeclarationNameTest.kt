package io.xmake.lang.lua.psi

import io.xmake.lang.XMakeTestCase

class LuaDeclarationNameTest : XMakeTestCase() {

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

        assertEquals(expectedKind, LuaIdentifierRoles.declarationKind(identifier))
        assertEquals(expectedKind != IdentifierDeclarationKind.UNKNOWN, LuaIdentifierRoles.isDeclarationName(identifier))
    }
}
