package io.xmake.lang.lua.psi.shape

import com.intellij.psi.PsiElement
import io.xmake.lang.XMakeTestCase

class LuaAssignmentInitializerShapesTest : XMakeTestCase() {

    fun testFindsMatchingLocalInitializerByDeclarationPosition() {
        assertEquals("path", initializerOf("local al<caret>ias, other = path, os")?.text)
        assertEquals("os", initializerOf("local alias, ot<caret>her = path, os")?.text)
    }

    fun testFindsMatchingLocalInitializerWithAttributes() {
        assertEquals("path", initializerOf("local al<caret>ias <const>, other <close> = path, os")?.text)
        assertEquals("os", initializerOf("local alias <const>, ot<caret>her <close> = path, os")?.text)
    }

    fun testFindsMatchingAssignmentInitializerByTargetPosition() {
        assertEquals("path", initializerOf("al<caret>ias, other = path, os")?.text)
        assertEquals("os", initializerOf("alias, ot<caret>her = path, os")?.text)
    }

    fun testSkipsMemberTargetsWhenCountingAssignments() {
        configureXMakeLua("t.x, y = 1, 2")
        val identifiers = com.intellij.psi.util.PsiTreeUtil
            .findChildrenOfType(myFixture.file, io.xmake.lang.lua.psi.LuaIdentifier::class.java)
            .groupBy { it.text }
        val memberX = identifiers.getValue("x").first()
        val bareY = identifiers.getValue("y").first()

        assertNull(LuaAssignmentInitializerShapes.initializerExpression(memberX))
        assertEquals("2", LuaAssignmentInitializerShapes.initializerExpression(bareY)?.text)
    }

    fun testReturnsRecoveredInitializerExpressionAfterEqualsAndNullWithoutEquals() {
        assertNotNull(initializerOf("local al<caret>ias ="))
        assertNull(initializerOf("local al<caret>ias"))
    }

    private fun initializerOf(code: String): PsiElement? {
        val identifier = identifierAtCaret(code)
        return LuaAssignmentInitializerShapes.initializerExpression(identifier)
    }
}
