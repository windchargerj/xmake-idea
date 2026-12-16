package io.xmake.lang.xmake.analysis.inference.receiver

import com.intellij.psi.PsiElement
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.test.dsl.ConfiguredCodeView

class LocalModuleAssignmentTest : XMakeTestCase() {

    private fun scenario(body: String) = code {
        file("mods/a/hello.lua", luaModule("origin", "from_a"))
        file("mods/b/hello.lua", luaModule("origin", "from_b"))
        targetHook(body = """
            import("hello", {rootdir = "mods/a", alias = "ha"})
            import("hello", {rootdir = "mods/b", alias = "hb"})
            $body
        """)
    }

    private fun ConfiguredCodeView.checkOrigin(target: PsiElement, root: String) {
        val module = projectFile("mods/$root/hello.lua")
        val declaration = target.navigationElement
        assertEquals(module.virtualFile, declaration.containingFile.virtualFile)
        // A plain-text module may expose a single leaf for the whole file.
        val origin = requireNotNull(module.findElementAt(module.text.indexOf("origin()")))
        assertEquals(origin.textOffset, declaration.textOffset)
    }

    private fun assertOrigins(vararg roots: String, body: String) {
        scenario(body).editor {
            val calls = identifiers("origin")
            assertEquals(body, roots.size, calls.size)
            for ((call, root) in calls.zip(roots.asList())) {
                val target = requireNotNull(file.findReferenceAt(call.textOffset)?.resolve()) {
                    "Unresolved origin at ${call.textOffset} in $body"
                }
                checkOrigin(target, root)
            }
        }
    }

    private fun assertNoOrigin(body: String) {
        scenario(body).reference { resolvesNothing() }
    }

    // The call sees B. A conservative analysis may decline to navigate, but A is stale.
    private fun assertOnlyBIfResolved(body: String) {
        scenario(body).editor {
            val call = identifiers("origin").single()
            val reference = requireNotNull(file.findReferenceAt(call.textOffset))
            reference.resolve()?.let { checkOrigin(it, "b") }
        }
    }

    fun testAssignmentChangesMemberNavigation() {
        assertOrigins("b", body = """
            local copy = ha
            copy = hb
            copy.origin()
        """)
    }

    fun testAssignmentKeepsVariableNavigationAtTheDeclaration() {
        scenario("""
            local copy = ha
            copy = hb
            co<caret>py.origin()
        """).reference {
            pointsTo("copy")
        }
    }

    fun testCompletionUsesTheValueCopiedAfterAssignment() {
        scenario("""
            local copy
            copy = hb
            local forwarded = copy
            copy = ha
            forwarded.<caret>
        """).completion {
            shows("from_b", "origin")
            hides("from_a")
        }
    }

    fun testAReassignmentReadsTheOldValueBeforeWritingTheNewOne() {
        assertOrigins("b", body = """
            local copy = ha
            copy = hb
            copy = copy
            copy.origin()
        """)
    }

    fun testTheRightHandSideOfASwapUsesBothPreviousValues() {
        assertOrigins("b", "a", body = """
            local left, right = ha, hb
            left, right = right, left
            left.origin()
            right.origin()
        """)
    }

    fun testAFieldAssignmentDoesNotReplaceTheReceiverOrShiftOtherSlots() {
        assertOrigins("a", "b", body = """
            local box, copy = ha, ha
            box.copy, copy = nil, hb
            box.origin()
            copy.origin()
        """)
    }

    fun testAnInnerWriteToAShadowDoesNotChangeTheOuterValue() {
        assertOrigins("a", body = """
            local copy = ha
            do
                local copy = copy
                copy = hb
            end
            copy.origin()
        """)
    }

    fun testAWriteInAnUnconditionalBlockSurvivesItsEnd() {
        assertOrigins("b", body = """
            local copy = ha
            do copy = hb end
            if false then copy = ha end
            copy.origin()
        """)
    }

    fun testUnknownRightHandSideDropsTheOldValueAndStillShadowsTheImport() {
        assertNoOrigin("""
            local ha = hb
            ha = choose()
            ha.or<caret>igin()
        """)
    }

    fun testAssigningATableRemovesOldCompletions() {
        scenario("""
            local copy = ha
            copy = {}
            copy.<caret>
        """).completion {
            hides("from_a", "from_b", "origin")
        }
    }

    fun testConditionalWriteMayChangeTheValue() {
        assertNoOrigin("""
            local copy = ha
            if flag then copy = hb end
            copy.or<caret>igin()
        """)
    }

    fun testTheLoopMayHaveRunZeroTimes() {
        assertNoOrigin("""
            local copy = ha
            while more() do copy = hb end
            copy.or<caret>igin()
        """)
    }

    fun testAReadInsideTheWritingBranchSeesTheAssignment() {
        assertOrigins("b", body = """
            local copy = ha
            if flag then
                copy = hb
                copy.origin()
            end
        """)
    }

    fun testALaterDefiniteWriteSupersedesAnUncertainOne() {
        assertOrigins("b", body = """
            local copy = ha
            if flag then copy = nil end
            copy = hb
            copy.origin()
        """)
    }

    fun testAWriteFromThePreviousIterationMayBeVisible() {
        assertNoOrigin("""
            local copy = ha
            while flag do
                copy.or<caret>igin()
                copy = hb
            end
        """)
    }

    fun testAWriteInAnotherBranchMayReachTheNextIteration() {
        assertNoOrigin("""
            local copy = ha
            while more() do
                if choose_b() then copy = hb else copy.or<caret>igin() end
            end
        """)
    }

    fun testClosureReadAfterAConditionalWriteHasNoUniqueOrigin() {
        assertNoOrigin("""
            local copy = ha
            local function read()
                copy.or<caret>igin()
            end
            if flag then copy = hb end
            read()
        """)
    }

    fun testConditionalClosureWriteLeavesNoUniqueOrigin() {
        assertNoOrigin("""
            local copy = ha
            local function replace() copy = hb end
            if flag then replace() end
            copy.or<caret>igin()
        """)
    }

    fun testClosureReadDoesNotUseTheValueFromBeforeReassignment() {
        assertOnlyBIfResolved("""
            local copy = ha
            local function read()
                copy.origin()
            end
            copy = hb
            read()
        """)
    }

    fun testClosureWriteInvalidatesThePreviousOrigin() {
        assertOnlyBIfResolved("""
            local copy = ha
            local function replace() copy = hb end
            copy = ha
            replace()
            copy.origin()
        """)
    }
}
