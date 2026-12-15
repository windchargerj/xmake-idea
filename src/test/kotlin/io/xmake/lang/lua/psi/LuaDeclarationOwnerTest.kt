package io.xmake.lang.lua.psi

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase

class LuaDeclarationOwnerTest : XMakeTestCase() {

    fun testPhysicalOwnerDelegatesPsiIdentityAndLanguageToIdentifier() {
        val file = configureXMakeLua(
            """
            local value = 1
            local other = 2
            """.trimIndent()
        )
        val identifiers = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
        val value = identifiers.single { it.text == "value" }
        val other = identifiers.single { it.text == "other" }
        val owner = LuaDeclarationOwners.physical(value)

        assertSame(value, owner.nameIdentifier())
        assertSame(value.language, owner.language)
        assertSame(value.parent, owner.parent)
        assertSame(file, owner.containingFile)
        assertEquals(value.textRange, owner.textRange)
        assertEquals(value.textOffset, owner.textOffset)
        assertEquals(value.textLength, owner.textLength)
        assertEquals(value.text, owner.text)
        assertSame(value, owner.navigationElement)
        assertEquals(value.isValid, owner.isValid)
        assertEquals(value.isWritable, owner.isWritable)
        assertTrue(owner.isEquivalentTo(LuaDeclarationOwners.physical(value)))
        assertTrue(owner.isEquivalentTo(value))
        assertFalse(owner.isEquivalentTo(LuaDeclarationOwners.physical(other)))
    }

    fun testPhysicalOwnerRenameReturnsOwnerBackedByReplacementIdentifier() {
        val file = configureXMakeLua("local value = 1")
        val value = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java).single()
        val renamed = LuaDeclarationOwners.physical(value).setName("renamedValue")

        assertTrue(renamed is LuaDeclarationOwner)
        assertEquals("renamedValue", (renamed as LuaDeclarationOwner).name)
        assertEquals("local renamedValue = 1", file.text)
    }

    /** A wrapper built before a rename outlives the reparse the rename reparses. It then
     *  serves the live identifier at the recorded position: the first namesake is not
     *  necessarily the one it was built on. */
    fun testStaleOwnerServesTheLiveIdentifierAtTheRecordedPosition() {
        val file = configureXMakeLua(
            """
            local value = 1
            local value = 2
            """.trimIndent()
        )
        val identifiers = PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
            .filter { it.text == "value" }
            .sortedBy { it.textOffset }
        val second = identifiers[1]
        val stale = LuaDeclarationOwners.physical(second)

        LuaDeclarationOwners.physical(second).setName("renamedValue")

        assertEquals("local value = 1\nlocal renamedValue = 2", file.text)
        assertEquals("renamedValue", (stale.getNameIdentifier() as LuaIdentifier).text)
    }
}
