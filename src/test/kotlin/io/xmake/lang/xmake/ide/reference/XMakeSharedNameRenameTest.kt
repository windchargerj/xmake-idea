package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.editor.ex.util.EditorUtil
import com.intellij.refactoring.BaseRefactoringProcessor.ConflictsInTestsException
import com.intellij.refactoring.rename.RenameHandlerRegistry
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.test.dsl.ConfiguredCodeView
import org.junit.Assert.assertThrows
import org.junit.function.ThrowingRunnable

class XMakeSharedNameRenameTest : XMakeTestCase() {
    fun testRebindingAddDepsBetweenHelperCallsProtectsTheSharedArgument() = code {
        """
        local function wire() add_deps("lib") end
        target("l<caret>ib")
        target("app")
            add_deps("lib")
            wire()
            function add_deps(name) seen = name end
            wire()
        """
    }.editor {
        val sharedArgument = file.text.indexOf("\"lib\"") + 1
        assertNull(requireNotNull(file.findReferenceAt(sharedArgument)).resolve())
        assertAmbiguousRename()

        renameDespiteConflicts()
        view().documentIs(
            """
            local function wire() add_deps("lib") end
            target("base")
            target("app")
                add_deps("base")
                wire()
                function add_deps(name) seen = name end
                wire()
            """
        )
    }

    fun testRebindingAddDepsBetweenIncludesAlsoMakesANewMatchUncertain() = code {
        file("shared/xmake.lua", """add_deps("lib", "base")""")
        """
        target("l<caret>ib")
        target_end()
        includes("shared")
        function add_deps(name) seen = name end
        includes("shared")
        """
    }.editor {
        val conflicts = assertAmbiguousRename()
        assertTrue(conflicts.any { it.contains("ambiguous for 'base'") })
        assertFalse(conflicts.any { it.contains("would make 'base' refer to it") })
        assertEquals("""add_deps("lib", "base")""", projectFile("shared/xmake.lua").text)
    }

    fun testADeclarationAlsoPassedToLuaCannotStartARename() = code {
        """
        local function declare() target("l<caret>ib") end
        declare()
        function target(name) seen = name end
        declare()
        """
    }.editor {
        val context = EditorUtil.getEditorDataContext(editor)
        assertNull(RenameHandlerRegistry.getInstance().getRenameHandler(context))
    }

    fun testAReopenedTargetDoesNotAuthorizeEditingItsLuaArgumentOnTheSecondLoad() = code {
        file("shared/xmake.lua", """target("lib") add_deps("lib")""")
        """
        target("l<caret>ib")
        target_end()
        includes("shared")
        function target(name) seen = name end
        includes("shared")
        """
    }.editor {
        assertAmbiguousRename()
        val shared = projectFile("shared/xmake.lua")
        assertEquals("""target("lib") add_deps("lib")""", shared.text)
        renameDespiteConflicts()
        view().documentContains("""target("base")""")
        assertEquals("""target("lib") add_deps("base")""", shared.text)
    }

    fun testSeparateLuaCallsWithTheSameArgumentsDoNotBlockTheXmakeRename() = code {
        """
        target("l<caret>ib")
        target("app")
            add_deps("lib")
        target_end()
        function target(name) seen = name end
        function add_deps(name) seen = name end
        target("lib")
        add_deps("lib")
        """
    }.editor {
        renameAtCaret("base").documentIs(
            """
            target("base")
            target("app")
                add_deps("base")
            target_end()
            function target(name) seen = name end
            function add_deps(name) seen = name end
            target("lib")
            add_deps("lib")
            """
        )
    }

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
        assertAmbiguousRename()

        // Even if the user proceeds past the conflict, only the unambiguous use can change.
        renameDespiteConflicts()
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
        assertAmbiguousRename()
        assertEquals("""target("lib") target_end()""", projectFile("shared/xmake.lua").text)
    }

    private fun ConfiguredCodeView.renameDespiteConflicts() {
        ConflictsInTestsException.withIgnoredConflicts<RuntimeException> {
            renameAtCaret("base")
        }
    }

    private fun ConfiguredCodeView.assertAmbiguousRename(): Collection<String> {
        val original = file.text
        val conflicts = assertThrows(ConflictsInTestsException::class.java, ThrowingRunnable { renameAtCaret("base") })
        assertTrue(conflicts.messages.toString(), conflicts.messages.any { it.contains("ambiguous for 'lib'") })
        view().documentIsExactly(original)
        return conflicts.messages
    }
}
