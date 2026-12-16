package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.ex.util.EditorUtil
import com.intellij.psi.search.LocalSearchScope
import com.intellij.usageView.UsageInfo
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.refactoring.BaseRefactoringProcessor.ConflictsInTestsException
import com.intellij.refactoring.rename.RenameHandlerRegistry
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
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

    fun testRenamingPreservesAnExplicitNamespaceQualifier() {
        code {
            """
            namespace("b")
                target("lib")
                target_end()
            namespace_end()
            target("demo")
                add_deps("b::l<caret>ib")
            target_end()
            """.trimIndent()
        }.editor {
            renameAtCaret("base")
                .documentContains("target(\"base\")")
                .documentContains("add_deps(\"b::base\")")
                .documentDoesNotContain("\"lib\"")
        }
    }

    fun testRenamingFromAQualifiedDependencyChangesOnlyTheOriginalName() {
        code {
            """
            target("a::lib")
            target_end()
            namespace("p")
                target("a::lib")
                target_end()
                target("app")
                    add_deps("a::l<caret>ib", "p::a::lib")
                target_end()
            namespace_end()
            """
        }.editor {
            renameAtCaret("base").documentIs(
                """
                target("a::base")
                target_end()
                namespace("p")
                    target("a::lib")
                    target_end()
                    target("app")
                        add_deps("a::base", "p::a::lib")
                    target_end()
                namespace_end()
                """,
            )
        }
    }

    fun testRenamingARelativeDependencyCannotRedirectItToAnExistingQualifiedName() {
        val source = """
            target("a::base")
            target_end()
            namespace("p")
                target("a::lib")
                target_end()
                target("app")
                    add_deps("a::l<caret>ib")
                target_end()
            namespace_end()
        """.trimIndent()
        code { source }.editor {
            val conflicts = assertThrows(ConflictsInTestsException::class.java, ThrowingRunnable { renameAtCaret("base") })
            assertTrue(conflicts.messages.joinToString(), conflicts.messages.any { "'a::lib' no longer refer to it" in it })
            view().documentIs(source.replace("<caret>", ""))
        }
    }

    fun testRenamingAGlobalDeclarationCannotCaptureARelativeQualifiedDependency() {
        val source = """
            target("a::co<caret>re")
            target_end()
            namespace("p")
                target("a::lib")
                target_end()
                target("app")
                    add_deps("a::lib")
                target_end()
            namespace_end()
        """.trimIndent()
        code { source }.editor {
            val conflicts = assertThrows(ConflictsInTestsException::class.java, ThrowingRunnable { renameAtCaret("lib") })
            assertTrue(conflicts.messages.joinToString(), conflicts.messages.any { "'a::lib' refer to it" in it })
            view().documentIs(source.replace("<caret>", ""))
        }
    }

    fun testRenamingIsRefusedWhenANewShortNameWouldBeCapturedByAGlobalObject() {
        val scenario = code {
            """
            target("base")
            target_end()
            namespace("b")
                target("lib")
                target_end()
                target("app")
                    add_deps("l<caret>ib")
                target_end()
            namespace_end()
            """.trimIndent()
        }
        scenario.editor {
            val conflicts = assertThrows(ConflictsInTestsException::class.java, ThrowingRunnable { renameAtCaret("base") })
            assertTrue(conflicts.messages.joinToString(), conflicts.messages.any { it.contains("'lib'") })
            view().documentContains("target(\"lib\")")
            view().documentContains("add_deps(\"lib\")")
        }
    }

    fun testRenamingIsRefusedWhenTheReferenceHasDifferentPossibleScopes() {
        val scenario = code {
            """
            local function shared()
                add_deps("shared")
            end
            target("sh<caret>ared", function() shared() end)
            option("shared", function() shared() end)
            """.trimIndent()
        }
        scenario.editor {
            val conflicts = assertThrows(ConflictsInTestsException::class.java, ThrowingRunnable { renameAtCaret("base") })
            assertTrue(conflicts.messages.joinToString(), conflicts.messages.any { it.contains("ambiguous") })
            view().documentContains("add_deps(\"shared\")")
            view().documentContains("target(\"shared\"")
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

    fun testRenamingAnOptionDependencyInAnArrayLeavesTargetAndOptionDataAlone() = code {
        """
        target("core")
        option("core")
        option("feature")
            add_deps({"co<caret>re"}, {note = "core"})
        target("app")
            add_deps({"core"})
            add_options("other", {"core"})
        """
    }.editor {
        renameAtCaret("base").documentIs(
            """
            target("core")
            option("base")
            option("feature")
                add_deps({"base"}, {note = "core"})
            target("app")
                add_deps({"core"})
                add_options("other", {"base"})
            """
        )
    }

    fun testRenamingALaterRequireConfChangesThePackageAndLeavesItsConfigAlone() = code {
        """
        package("codec")
        package_end()
        add_requires({"codec"})
        add_requireconfs("other", {"co<caret>dec"}, {configs = {label = "codec"}})
        """
    }.editor {
        renameAtCaret("decoder").documentIs(
            """
            package("decoder")
            package_end()
            add_requires({"decoder"})
            add_requireconfs("other", {"decoder"}, {configs = {label = "codec"}})
            """
        )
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
            val context = EditorUtil.getEditorDataContext(myFixture.editor)
            assertNull(RenameHandlerRegistry.getInstance().getRenameHandler(context))
            assertNull(myFixture.file.findReferenceAt(myFixture.caretOffset))
            view().documentIs("""target("co\x72e") target_end()""")
        }
    }

    /** One reopened object may have declaration sites in several loaded files. The declaration
     *  the caller invoked is always in the write scope, but other files enter only through its
     *  usages. */
    fun testRenameElementWritesOnlyFilesNamedByTheUsageSet() {
        val scenario = code {
            file("sub/xmake.lua", "target(\"core\") target_end()")
            """
            includes("sub")
            target("core")
            target_end()
            target("demo")
                add_deps("core")
            target_end()
            """.trimIndent()
        }

        scenario.editor {
            val declaration = myFixture.file.findString("core").first()
            val references = PsiTreeUtil.findChildrenOfType(myFixture.file, LuaString::class.java)
                .filter { LuaStaticStringLiterals.exactUnescapedStaticContentText(it) == "core" }
            val inScopeReference = requireNotNull(references.last())
            WriteCommandAction.runWriteCommandAction(project) {
                XMakeDeclaredNameRenameProcessor().renameElement(
                    declaration,
                    "base",
                    arrayOf(UsageInfo(inScopeReference)),
                    null,
                )
            }

            view().documentContains("add_deps(\"base\")")
            assertEquals("target(\"core\") target_end()", projectFile("sub/xmake.lua").text)
        }
    }
    fun testFindReferencesFollowsTheSearchScope() {
        val scenario = code {
            file("sub/xmake.lua", "target(\"core\") target_end()")
            """
            includes("sub")
            target("demo")
                add_deps("core")
            target_end()
            """.trimIndent()
        }
        scenario.editor {
            val declaration = projectFile("sub/xmake.lua").findString("core").single()
            val processor = XMakeDeclaredNameRenameProcessor()

            assertTrue(
                processor.findReferences(declaration, LocalSearchScope(declaration.containingFile), true).isEmpty(),
            )
            assertTrue(
                !processor.findReferences(declaration, GlobalSearchScope.allScope(declaration.project), true).isEmpty(),
            )
        }
    }
}

private fun com.intellij.psi.PsiFile.findString(content: String): List<LuaString> =
    PsiTreeUtil.findChildrenOfType(this, LuaString::class.java)
        .filter { LuaStaticStringLiterals.exactUnescapedStaticContentText(it) == content }
        .sortedBy { it.textOffset }
