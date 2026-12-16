package io.xmake.lang.xmake.analysis.inference.receiver

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.inference.identifier.IdentifierTypeInference
import io.xmake.lang.xmake.analysis.scopes.LookupContext
import io.xmake.lang.xmake.analysis.types.XMakeType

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

    private fun assertOrigin(root: String, body: String) {
        scenario(body).reference {
            val path = resolves().navigationElement.containingFile.virtualFile.path
            assertTrue("Expected origin in $root, got $path", path.endsWith("/mods/$root/hello.lua"))
        }
    }

    private fun assertUnknown(body: String) {
        scenario(body).editor {
            val use = identifierAtCaret()
            val context = LookupContext.forIdentifier(use)
            assertNull(IdentifierTypeInference.inferType(use, context))
            assertEquals(XMakeType.Unknown, MemberReceiverTypeInference.receiverType(use, use.name, context = context))
        }
    }

    fun testAssignmentChangesMemberNavigation() {
        assertOrigin("b", """
            local copy = ha
            copy = hb
            copy.or<caret>igin()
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
        assertOrigin("b", """
            local copy = ha
            copy = hb
            copy = copy
            copy.or<caret>igin()
        """)
    }

    fun testTheRightHandSideOfASwapUsesBothPreviousValues() {
        assertOrigin("a", """
            local left, right = ha, hb
            left, right = right, left
            right.or<caret>igin()
        """)
    }

    fun testAFieldAssignmentDoesNotReplaceTheReceiverOrShiftOtherSlots() {
        assertOrigin("b", """
            local box, copy = ha, ha
            box.copy, copy = nil, hb
            copy.or<caret>igin()
        """)
    }

    fun testAnInnerWriteToAShadowDoesNotChangeTheOuterValue() {
        assertOrigin("a", """
            local copy = ha
            do
                local copy = copy
                copy = hb
            end
            copy.or<caret>igin()
        """)
    }

    fun testAWriteInAnUnconditionalBlockSurvivesItsEnd() {
        assertOrigin("b", """
            local copy = ha
            do copy = hb end
            if false then copy = ha end
            copy.or<caret>igin()
        """)
    }

    fun testUnknownRightHandSideDropsTheOldValueAndStillShadowsTheImport() {
        assertUnknown("""
            local ha = hb
            ha = choose()
            h<caret>a.origin()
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
        assertUnknown("""
            local copy = ha
            if flag then copy = hb end
            co<caret>py.origin()
        """)
    }

    fun testTheLoopMayHaveRunZeroTimes() {
        assertUnknown("""
            local copy = ha
            while flag do copy = hb end
            co<caret>py.origin()
        """)
    }

    fun testAReadInsideTheWritingBranchSeesTheAssignment() {
        assertOrigin("b", """
            local copy = ha
            if flag then
                copy = hb
                copy.or<caret>igin()
            end
        """)
    }

    fun testALaterDefiniteWriteSupersedesAnUncertainOne() {
        assertOrigin("b", """
            local copy = ha
            if flag then copy = nil end
            copy = hb
            copy.or<caret>igin()
        """)
    }

    fun testAWriteFromThePreviousIterationMayBeVisible() {
        assertUnknown("""
            local copy = ha
            while flag do
                co<caret>py.origin()
                copy = hb
            end
        """)
    }

    fun testAWriteInAnotherBranchMayReachTheNextIteration() {
        assertUnknown("""
            local copy = ha
            while running do
                if flag then copy = hb else co<caret>py.origin() end
            end
        """)
    }

    fun testACapturedLocalMayHaveChangedWhenTheFunctionRuns() {
        assertUnknown("""
            local copy = ha
            local function read()
                co<caret>py.origin()
            end
            copy = hb
            read()
        """)
    }

    fun testACalledFunctionMayChangeACapturedLocal() {
        assertUnknown("""
            local copy = ha
            local function replace() copy = hb end
            copy = ha
            replace()
            co<caret>py.origin()
        """)
    }
}
