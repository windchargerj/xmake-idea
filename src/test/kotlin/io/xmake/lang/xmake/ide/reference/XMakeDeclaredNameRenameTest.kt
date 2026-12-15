package io.xmake.lang.xmake.ide.reference

import com.intellij.refactoring.BaseRefactoringProcessor.ConflictsInTestsException
import io.xmake.lang.XMakeTestCase
import org.junit.Assert.assertThrows
import org.junit.function.ThrowingRunnable

/** Renaming what a project declares: `target("core")` and every name that refers to it
 *  change together, in the file they are written in. */
class XMakeDeclaredNameRenameTest : XMakeTestCase() {

    fun testRenamingTheDeclarationRenamesEveryNameThatRefersToIt() {
        val scenario = code {
            file("sub/xmake.lua", "target(\"app\") add_deps(\"core\") target_end()")
            """
            includes("sub")
            target("co<caret>re")
            target_end()
            target("demo")
                add_deps("core")
            target_end()
            """.trimIndent()
        }
        scenario.editor {
            renameAtCaret("base")
                .documentContains("target(\"base\")")
                .documentDoesNotContain("\"core\"")
            assertEquals("target(\"app\") add_deps(\"base\") target_end()", projectFile("sub/xmake.lua").text)
        }
    }

    fun testRenamingFromANameThatRefersToItRenamesTheDeclaration() {
        code {
            """
            target("core")
            target_end()
            target("demo")
                add_deps("co<caret>re")
            target_end()
            """.trimIndent()
        }.editor {
            renameAtCaret("base")
                .documentContains("target(\"base\")")
                .documentContains("add_deps(\"base\")")
        }
    }

    fun testRenamingFromTheRootFileReachesADeclarationInAnIncludedFile() {
        val scenario = code {
            file("sub/xmake.lua", "target(\"core\") target_end()")
            """
            includes("sub")
            target("demo")
                add_deps("co<caret>re")
            target_end()
            """.trimIndent()
        }
        scenario.editor {
            renameAtCaret("base")
                .documentContains("add_deps(\"base\")")
            assertEquals("target(\"base\") target_end()", projectFile("sub/xmake.lua").text)
        }
    }

    /** An `includes` with a wildcard loads every file it matches, so a name one of them declares
     *  is one the project has: the reference resolves there. Renaming leaves the file as it is
     *  when the IDE reads it as plain Lua, for the reason
     *  [testANameInAFileTheIdeDoesNotReadAsXmakeStaysAsItIs] states. */
    fun testAWildcardIncludedLuaFileIsLeftAsItIsWhenRenaming() {
        val scenario = code {
            file("rules/one.lua", "target(\"core\") target_end()")
            file("rules/two.lua", "target(\"other\") add_deps(\"core\") target_end()")
            """
            includes("rules/*.lua")
            target("co<caret>re")
            target_end()
            """.trimIndent()
        }
        scenario.editor {
            renameAtCaret("base").documentContains("target(\"base\")")
            assertEquals("target(\"core\") target_end()", projectFile("rules/one.lua").text)
            assertEquals("target(\"other\") add_deps(\"core\") target_end()", projectFile("rules/two.lua").text)
        }
    }

    /** The same wildcard, over files the IDE reads as xmake: every one of them is renamed. */
    fun testAWildcardOverXmakeFilesRenamesEveryFileItLoads() {
        val scenario = code {
            file("rules/one/xmake.lua", "target(\"core\") target_end()")
            file("rules/two/xmake.lua", "target(\"other\") add_deps(\"core\") target_end()")
            """
            includes("rules/*/xmake.lua")
            target("demo")
                add_deps("co<caret>re")
            target_end()
            """.trimIndent()
        }
        scenario.editor {
            renameAtCaret("base")
                .documentContains("add_deps(\"base\")")
            assertEquals("target(\"base\") target_end()", projectFile("rules/one/xmake.lua").text)
            assertEquals("target(\"other\") add_deps(\"base\") target_end()", projectFile("rules/two/xmake.lua").text)
        }
    }

    fun testAnOptionOfTheSameNameStaysAsItIs() {
        code {
            """
            target("core")
            target_end()
            option("core")
            option_end()
            target("demo")
                add_deps("core")
                add_options("co<caret>re")
            target_end()
            """.trimIndent()
        }.editor {
            renameAtCaret("base")
                .documentContains("option(\"base\")")
                .documentContains("add_options(\"base\")")
                .documentContains("target(\"core\")")
                .documentContains("add_deps(\"core\")")
        }
    }

    fun testTheQuotesANameIsWrittenInStayAsTheyAre() {
        val scenario = code {
            file("sub/xmake.lua", "target('core') target_end()")
            """
            includes("sub")
            target("demo")
                add_deps('co<caret>re')
            target_end()
            """.trimIndent()
        }
        scenario.editor {
            renameAtCaret("base")
                .documentContains("add_deps('base')")
            assertEquals("target('base') target_end()", projectFile("sub/xmake.lua").text)
        }
    }

    fun testANameWrittenInLongBracketsKeepsThem() {
        code {
            """
            target([[co<caret>re]])
            target_end()
            """.trimIndent()
        }.editor {
            renameAtCaret("base").documentIs("target([[base]])\ntarget_end()")
        }
    }

    fun testRenamingToANameTheProjectAlreadyDeclaresIsReportedBeforeAnythingChanges() {
        val scenario = code {
            """
            target("co<caret>re")
            target_end()
            target("demo")
            target_end()
            """.trimIndent()
        }
        scenario.editor {
            val conflicts = assertThrows(ConflictsInTestsException::class.java, ThrowingRunnable { renameAtCaret("demo") })
            assertEquals(1, conflicts.messages.size)
            assertTrue(conflicts.messages.single(), conflicts.messages.single().contains("The project already declares target 'demo'"))
            view().documentContains("target(\"core\")")
        }
    }

    fun testANameInAFileTheIdeDoesNotReadAsXmakeStaysAsItIs() {
        val scenario = code {
            file("targets.lua", "target(\"demo\") add_deps(\"core\") target_end()")
            """
            includes("targets.lua")
            target("co<caret>re")
            target_end()
            """.trimIndent()
        }
        scenario.editor {
            renameAtCaret("base").documentContains("target(\"base\")")
            assertEquals("target(\"demo\") add_deps(\"core\") target_end()", projectFile("targets.lua").text)
        }
    }

    fun testANameThatDoesNotReadBackFromEveryStringAsItIsWrittenIsRefusedBeforeAnythingChanges() {
        val scenario = code {
            file("sub/xmake.lua", "target(\"core\") target_end()")
            """
            includes("sub")
            target("demo")
                add_deps('co<caret>re')
            target_end()
            """.trimIndent()
        }
        scenario.editor {
            val refusal = assertThrows(RuntimeException::class.java, ThrowingRunnable { renameAtCaret("it's") })
            assertTrue(refusal.message, refusal.message!!.contains("'it's' cannot be written"))
            view().documentContains("add_deps('core')")
            assertEquals("target(\"core\") target_end()", projectFile("sub/xmake.lua").text)
        }
    }

    fun testANameThatNeedsAnEscapeIsNotRenamed() {
        code {
            """target("co\x72<caret>e") target_end()"""
        }.editor {
            assertThrows(AssertionError::class.java, ThrowingRunnable { renameAtCaret("base") })
            view().documentIs("""target("co\x72e") target_end()""")
        }
    }
}
