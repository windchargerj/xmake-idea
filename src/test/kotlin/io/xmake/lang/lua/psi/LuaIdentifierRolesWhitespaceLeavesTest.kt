package io.xmake.lang.lua.psi

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.analysis.LuaLabelVisibility
import io.xmake.lang.lua.analysis.validation.LuaLabelValidation

/**
 * The label/field-access predicates must locate their anchor tokens across
 * intervening whitespace (`:: label ::`, `t . field`), not just the compact
 * spellings. PsiTreeUtil.prevVisibleLeaf/nextVisibleLeaf semantics.
 */
class LuaIdentifierRolesWhitespaceLeavesTest : XMakeTestCase() {

    fun testSpacedLabelDeclarationIsRecognized() {
        val declaration = identifierAtCaret(
            """
            do
            :: la<caret>bel ::
            end
            """.trimIndent()
        )

        assertTrue(LuaIdentifierRoles.isLabel(declaration))
        assertFalse(LuaIdentifierRoles.isUnresolvedVariableCandidate(declaration))
        assertNull(LuaLabelValidation.validate(declaration))
    }

    fun testSpacedGotoReferenceResolvesItsSpacedLabel() {
        val reference = identifierAtCaret(
            """
            do
            :: label ::
                print("x")
                goto la<caret>bel
            end
            """.trimIndent()
        )

        assertTrue(LuaIdentifierRoles.isGotoLabelReference(reference))
        assertEquals("label", LuaLabelVisibility.resolveLabelReference(reference)?.text)
        assertNull(LuaLabelValidation.validate(reference))
    }

    fun testCompactLabelStillRecognized() {
        val declaration = identifierAtCaret("do\n::la<caret>bel::\nend")

        assertTrue(LuaIdentifierRoles.isLabel(declaration))
        assertFalse(LuaIdentifierRoles.isUnresolvedVariableCandidate(declaration))
        assertNull(LuaLabelValidation.validate(declaration))
    }

    fun testSpacedTableFieldAccessIsRecognized() {
        val field = identifierAtCaret("local t = {}\nprint(t . fi<caret>eld)")

        assertTrue(LuaIdentifierRoles.isTableFieldAccess(field))
        assertFalse(LuaIdentifierRoles.isUnresolvedVariableCandidate(field))
    }

    fun testCompactTableFieldAccessStillRecognized() {
        val field = identifierAtCaret("local t = {}\nprint(t.fi<caret>eld)")

        assertTrue(LuaIdentifierRoles.isTableFieldAccess(field))
        assertFalse(LuaIdentifierRoles.isUnresolvedVariableCandidate(field))
    }
}
