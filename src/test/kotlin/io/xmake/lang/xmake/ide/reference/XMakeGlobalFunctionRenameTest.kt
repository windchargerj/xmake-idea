package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.refactoring.BaseRefactoringProcessor.ConflictsInTestsException
import com.intellij.refactoring.rename.RenamePsiElementProcessor
import com.intellij.util.IncorrectOperationException
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaDeclarationOwners
import org.junit.Assert.assertThrows
import org.junit.function.ThrowingRunnable

class XMakeGlobalFunctionRenameTest : XMakeTestCase() {

    private val builtinThenLua = """
        function configure() set_kind("binary") end
        configure()
        function set_<caret>kind(value) return value end
        configure()
    """.trimIndent()

    fun testNeitherDefinitionCanBeRenamedAwayFromASharedCall() {
        val script = """
            function use() helper() end
            function helper() return 1 end
            use()
            function helper() return 2 end
            use()
        """.trimIndent()
        checkConflict(script.replace("helper() return 1", "hel<caret>per() return 1"))
        checkConflict(script.replace("helper() return 2", "hel<caret>per() return 2"))
    }

    fun testAnAssignedFunctionSharesTheCallWithTheEarlierDefinition() {
        val script = """
            function use() helper() end
            function helper() end
            use()
            hel<caret>per = function() end
            use()
        """.trimIndent()
        checkConflict(script)
        checkConflict(script, renameIdentifier = true)
    }

    fun testAFunctionThatSharesACallWithABuiltinCannotBeRenamed() {
        checkConflict(builtinThenLua)
    }

    fun testRenamingFromAStableUseAlsoProtectsTheSharedCall() {
        val script = """
            function use() helper() end
            function helper() end
            hel<caret>per()
            use()
            function helper() end
            use()
        """.trimIndent()
        configureXMakeLua(script)
        assertThrows(ConflictsInTestsException::class.java, ThrowingRunnable {
            myFixture.renameElementAtCaretUsingHandler("revised")
        })
        assertEquals(script.replace("<caret>", ""), myFixture.editor.document.text)
    }

    fun testRepeatedCallsToOneGlobalStillRenameTogether() {
        checkRename(
            "function hel<caret>per() end\nfunction use() helper() end\nuse()\nuse()",
            "function revised() end\nfunction use() revised() end\nuse()\nuse()",
        )
    }

    fun testContinuingPastTheConflictCannotWriteJustTheDeclaration() {
        val owner = LuaDeclarationOwners.physical(identifierAtCaret(builtinThenLua))
        val processor = RenamePsiElementProcessor.forElement(owner)
        WriteCommandAction.runWriteCommandAction(project) {
            assertThrows(IncorrectOperationException::class.java, ThrowingRunnable {
                processor.renameElement(owner, "revised", emptyArray(), null)
            })
        }
        assertEquals(builtinThenLua.replace("<caret>", ""), myFixture.editor.document.text)
    }

    fun testSeparateCallsRenameOnlyTheSelectedDefinitionAndItsUse() {
        checkRename(
            "function helper() end\nhelper()\nfunction hel<caret>per() end\nhelper()",
            "function helper() end\nhelper()\nfunction revised() end\nrevised()",
        )
    }

    fun testAnUnrelatedAssignmentWithTheSameNameCanStillBeRenamed() {
        val shared = "function use() helper() end\nfunction helper() end\nuse()\nfunction helper() end\nuse()"
        checkRename(
            "$shared\nhel<caret>per = function() end\nhelper()",
            "$shared\nrevised = function() end\nrevised()",
        )
    }

    fun testAShadowingLocalStillRenamesIndependently() {
        checkRename(
            "function helper() end\nlocal function hel<caret>per() end\nhelper()",
            "function helper() end\nlocal function revised() end\nrevised()",
        )
    }

    private fun checkConflict(script: String, renameIdentifier: Boolean = false) {
        val declaration = identifierAtCaret(script)
        val target = if (renameIdentifier) declaration else LuaDeclarationOwners.physical(declaration)
        val conflict = assertThrows(ConflictsInTestsException::class.java, ThrowingRunnable {
            myFixture.renameElement(target, "revised")
        })
        assertTrue(conflict.messages.joinToString(), conflict.messages.any { declaration.name in it && "same call" in it })
        assertEquals(script.replace("<caret>", ""), myFixture.editor.document.text)
    }

    private fun checkRename(script: String, expected: String) {
        myFixture.renameElement(LuaDeclarationOwners.physical(identifierAtCaret(script)), "revised")
        assertEquals(expected, myFixture.editor.document.text)
    }
}
