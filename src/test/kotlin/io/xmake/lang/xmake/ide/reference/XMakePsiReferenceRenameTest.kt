package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiNameIdentifierOwner
import com.intellij.psi.PsiReference
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.IncorrectOperationException
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaDeclarationOwners
import io.xmake.lang.lua.psi.LuaIdentifier

class XMakePsiReferenceRenameTest : XMakeTestCase() {

    fun testLocalVariableReferenceCanBeRenamed() {
        val reference = configureAndFindReference(
            """
            local value = 1
            local copy = val<caret>ue
            """.trimIndent()
        )

        WriteCommandAction.runWriteCommandAction(project) {
            reference.handleElementRename("renamedValue")
        }

        assertContainsElements(
            PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java).mapNotNull { it.name },
            listOf("renamedValue")
        )
        assertFalse(myFixture.file.text.contains("local copy = value"))
    }

    fun testPlatformRenameFromReferenceCaretRenamesDeclarationAndUse() {
        code {
            """
            local value = 1
            local copy = val<caret>ue
            """
        }.editor {
            renameAtCaret("renamedValue")
                .documentContains("local renamedValue = 1")
                .documentContains("local copy = renamedValue")
                .documentDoesNotContain("local value = 1")
        }
    }

    fun testSyntheticApiReferenceCannotBeRenamed() {
        val reference = configureAndFindReference(
            """
            local joined = path.jo<caret>in("src", "main.c")
            """.trimIndent()
        )
        val originalText = myFixture.file.text

        WriteCommandAction.runWriteCommandAction(project) {
            reference.handleElementRename("renamedJoin")
        }

        assertEquals(originalText, myFixture.file.text)
        assertFalse(myFixture.file.text.contains("renamedJoin"))
    }

    fun testSyntheticApiDeclarationOwnerIsReadOnly() {
        val reference = configureAndFindReference(
            """
            local joined = path.jo<caret>in("src", "main.c")
            """.trimIndent()
        )
        val target = requireNotNull(reference.resolve() as? PsiNameIdentifierOwner)

        assertFalse(target.isWritable)
    }

    fun testSyntheticApiDeclarationOwnerSetNameThrows() {
        val reference = configureAndFindReference(
            """
            local joined = path.jo<caret>in("src", "main.c")
            """.trimIndent()
        )
        val target = requireNotNull(reference.resolve() as? PsiNameIdentifierOwner)
        val originalProjectText = myFixture.file.text
        val originalSyntheticText = target.containingFile.text

        try {
            WriteCommandAction.runWriteCommandAction(project) {
                target.setName("renamedJoin")
            }
            fail("Expected direct synthetic API declaration rename to fail")
        } catch (error: IncorrectOperationException) {
            assertTrue(error.message.orEmpty().contains("synthetic API declaration"))
        }

        assertEquals(originalProjectText, myFixture.file.text)
        assertEquals(originalSyntheticText, target.containingFile.text)
    }

    fun testSyntheticApiDeclarationIdentifierSetNameThrows() {
        val reference = configureAndFindReference(
            """
            local joined = path.jo<caret>in("src", "main.c")
            """.trimIndent()
        )
        val target = requireNotNull(reference.resolve() as? PsiNameIdentifierOwner)
        val identifier = requireNotNull(target.nameIdentifier as? PsiNameIdentifierOwner)
        val originalProjectText = myFixture.file.text
        val originalSyntheticText = target.containingFile.text

        assertSame(target, identifier)

        try {
            WriteCommandAction.runWriteCommandAction(project) {
                identifier.setName("renamedJoin")
            }
            fail("Expected direct synthetic API declaration identifier rename to fail")
        } catch (error: IncorrectOperationException) {
            assertTrue(error.message.orEmpty().contains("synthetic API declaration"))
        }

        assertEquals(originalProjectText, myFixture.file.text)
        assertEquals(originalSyntheticText, target.containingFile.text)
    }

    fun testUnresolvedReferenceCandidateCanBeRenamed() {
        val reference = configureAndFindReference(
            """
            missing_<caret>api()
            """.trimIndent()
        )

        WriteCommandAction.runWriteCommandAction(project) {
            reference.handleElementRename("renamedApi")
        }

        assertTrue(myFixture.file.text.contains("renamedApi"))
        assertFalse(myFixture.file.text.contains("missing_api"))
    }

    fun testIncompleteModuleCallDoesNotAuthorizeRenamingTheMember() {
        val reference = configureAndFindReference(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {alias = "j"})
                    j.enco<caret>de
                end)
            target_end()
            """.trimIndent()
        )
        assertNull(reference.resolve())
        val originalText = myFixture.file.text
        WriteCommandAction.runWriteCommandAction(project) {
            reference.handleElementRename("renamedEncode")
        }
        assertEquals(originalText, myFixture.file.text)
    }

    fun testUnresolvedMemberOfShadowedModuleCannotBeRenamed() {
        val reference = configureAndFindReference(
            """
            local path = {}
            path.jo<caret>in("src", "main.c")
            """.trimIndent()
        )
        assertNull(reference.resolve())
        val originalText = myFixture.file.text

        WriteCommandAction.runWriteCommandAction(project) {
            reference.handleElementRename("renamedJoin")
        }

        assertEquals(originalText, myFixture.file.text)
    }

    fun testBindToSyntheticApiDeclarationThrows() {
        val reference = configureAndFindReference(
            """
            local joined = path.jo<caret>in("src", "main.c")
            """.trimIndent()
        )
        val target = requireNotNull(reference.resolve() as? PsiNameIdentifierOwner)

        try {
            reference.bindToElement(target)
            fail("Expected binding to synthetic API declaration to fail")
        } catch (error: IncorrectOperationException) {
            assertTrue(error.message.orEmpty().contains("synthetic API declaration"))
        }
    }

    fun testBindToPhysicalDeclarationRenamesReference() {
        val reference = configureAndFindReference(
            """
            local value = 1
            local other = 2
            local copy = val<caret>ue
            """.trimIndent()
        )
        val otherIdentifier = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaIdentifier::class.java)
            .first { it.text == "other" }

        WriteCommandAction.runWriteCommandAction(project) {
            reference.bindToElement(LuaDeclarationOwners.physical(otherIdentifier))
        }

        assertTrue(myFixture.file.text.contains("local copy = other"))
        assertFalse(myFixture.file.text.contains("local copy = value"))
    }

    fun testBindToNonIdentifierThrows() {
        val reference = configureAndFindReference(
            """
            local value = 1
            local copy = val<caret>ue
            """.trimIndent()
        )

        try {
            reference.bindToElement(myFixture.file)
            fail("Expected binding to non-identifier to fail")
        } catch (error: IncorrectOperationException) {
            assertTrue(error.message.orEmpty().contains("Cannot bind XMake reference"))
        }
    }

    private fun configureAndFindReference(code: String): PsiReference {
        configureXMakeLua(code)
        val reference = requireNotNull(myFixture.file.findReferenceAt(myFixture.caretOffset))
        assertSame(identifierAtCaret(), reference.element)
        return reference
    }
}
