package io.xmake.lang.lua.editor.reference

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier

class LuaPsiReferenceTest : XMakeTestCase() {

    fun testGenericReferenceContractUsesIdentifierIdentityAndLiveValues() {
        assertGenericContract(
            """
            local value = 1
            local copy = val<caret>ue
            """.trimIndent(),
            expectedName = "value"
        )
        assertGenericContract(
            """
            local substantiallyLongerName = 1
            local copy = substantiallyLonger<caret>Name
            """.trimIndent(),
            expectedName = "substantiallyLongerName"
        )
    }

    private fun assertGenericContract(source: String, expectedName: String) {
        val identifier = identifierAtCaret(source)
        val reference = TestReference(identifier)

        assertTrue("test identifier must have a non-zero text offset", identifier.textOffset > 0)
        assertSame(identifier, reference.element)
        assertEquals(TextRange(0, identifier.textLength), reference.rangeInElement)
        assertEquals(identifier.textRange, reference.rangeInElement.shiftRight(identifier.textOffset))
        assertEquals(identifier.textRange, reference.absoluteRange)
        assertEquals(expectedName, reference.canonicalText)
        assertEquals(identifier.name, reference.canonicalText)
        assertTrue(reference.isSoft)
        assertTrue(reference.variants.isEmpty())
    }

    private class TestReference(identifier: LuaIdentifier) : LuaPsiReference(identifier) {
        override fun resolve(): PsiElement? = null

        override fun isReferenceTo(element: PsiElement): Boolean = false

        override fun handleElementRename(newElementName: String): PsiElement = identifier

        override fun bindToElement(element: PsiElement): PsiElement = identifier
    }
}
