package io.xmake.lang.xmake.ide.reference

import com.intellij.refactoring.BaseRefactoringProcessor.ConflictsInTestsException
import io.xmake.lang.XMakeTestCase
import org.junit.Assert.assertThrows
import org.junit.function.ThrowingRunnable

class XMakeSharedNameRenameTest : XMakeTestCase() {
    fun testAUsageInTheSameFileDoesNotAuthorizeEditingAPartiallyResolvedCall() = code {
        """
        local function wire() add_deps("lib") end
        local function fixed() add_deps("p::l<caret>ib") end
        namespace("p")
            target("lib")
            target("app")
                wire()
                fixed()
        namespace_end()
        namespace("q")
            target("app")
                wire()
                fixed()
        namespace_end()
        """
    }.editor {
        val original = file.text
        val conflicts = assertThrows(ConflictsInTestsException::class.java, ThrowingRunnable { renameAtCaret("base") })
        assertTrue(conflicts.messages.any { it.contains("ambiguous for 'lib'") })
        view().documentIsExactly(original)

        // Even if the user proceeds past the conflict, only the unambiguous use can change.
        ConflictsInTestsException.withIgnoredConflicts<RuntimeException> {
            renameAtCaret("base")
        }
        view().documentIs(
            """
            local function wire() add_deps("lib") end
            local function fixed() add_deps("p::base") end
            namespace("p")
                target("base")
                target("app")
                    wire()
                    fixed()
            namespace_end()
            namespace("q")
                target("app")
                    wire()
                    fixed()
            namespace_end()
            """
        )
    }

    fun testReopeningOneObjectDoesNotMakeASharedDeclarationSafeToRename() = code {
        file("shared/xmake.lua", """target("lib") target_end()""")
        """
        namespace("p")
            target("l<caret>ib")
            target_end()
            includes("shared")
        namespace_end()
        namespace("q")
            includes("shared")
        namespace_end()
        """
    }.editor {
        val conflicts = assertThrows(ConflictsInTestsException::class.java, ThrowingRunnable { renameAtCaret("base") })
        assertTrue(conflicts.messages.any { it.contains("ambiguous for 'lib'") })
        view().documentContains("target(\"lib\")")
        assertEquals("""target("lib") target_end()""", projectFile("shared/xmake.lua").text)
    }
}
