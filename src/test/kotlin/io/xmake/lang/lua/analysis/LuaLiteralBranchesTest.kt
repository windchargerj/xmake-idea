package io.xmake.lang.lua.analysis

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.analysis.LuaLiteralBranches.Verdict
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.parseXMakeLua

class LuaLiteralBranchesTest : XMakeTestCase() {

    fun testAllFalseOrNilWithoutElseStillEvaluatesEveryConditionInOrder() {
        val flow = analyzeIf("if false then a() elseif nil then b() elseif false then c() end")
        assertTrue(flow.canSkipAll)
        assertNull(flow.blockThatAlwaysRuns)
        assertEquals(listOf(Verdict.NEVER, Verdict.NEVER, Verdict.NEVER), flow.branches.map { it.verdict })
        assertEquals(listOf("false", "nil", "false"), flow.conditionsEvaluatedOnEveryLoad.map { it.text })
        assertEquals(flow.branches.map { it.condition }, flow.conditionsEvaluatedOnEveryLoad)
    }

    fun testElseAfterFalseAndNilAlwaysRunsWithoutAddingACondition() {
        val flow = analyzeIf("if nil then a() elseif false then b() else c() end")
        assertFalse(flow.canSkipAll)
        assertEquals(listOf(Verdict.NEVER, Verdict.NEVER, Verdict.ALWAYS), flow.branches.map { it.verdict })
        assertEquals("c()", flow.blockThatAlwaysRuns?.text?.trim())
        assertEquals(listOf("nil", "false"), flow.conditionsEvaluatedOnEveryLoad.map { it.text })
    }

    fun testChecksStopAtFirstPossibleBranchAfterNil() {
        val flow = analyzeIf("if nil then a() elseif check() then b() elseif later() then c() end")
        assertTrue(flow.canSkipAll)
        assertNull(flow.blockThatAlwaysRuns)
        assertEquals(listOf(Verdict.NEVER, Verdict.MAYBE, Verdict.MAYBE), flow.branches.map { it.verdict })
        assertEquals(listOf("nil", "check()"), flow.conditionsEvaluatedOnEveryLoad.map { it.text })
    }

    fun testUnknownWithoutElseCanSkipAll() {
        assertTrue(analyzeIf("if flag then a() end").canSkipAll)
    }

    fun testTrueAfterUnknownPreventsSkippingAllEvenWithoutElse() {
        assertFalse(analyzeIf("if flag then a() elseif true then b() end").canSkipAll)
    }

    fun testTrueAfterUnknownClosesFallthroughToElse() {
        assertBranchVerdicts(
            "if flag then a() elseif true then b() else c() end",
            listOf(Verdict.MAYBE, Verdict.MAYBE, Verdict.NEVER),
        )
    }

    fun testTrueAfterUnknownClosesFallthroughToLaterElseif() {
        assertBranchVerdicts(
            "if flag then a() elseif true then b() elseif other then c() else d() end",
            listOf(Verdict.MAYBE, Verdict.MAYBE, Verdict.NEVER, Verdict.NEVER),
        )
    }

    private fun analyzeIf(source: String): LuaLiteralBranches.If {
        val file = parseXMakeLua(source)
        val statement = requireNotNull(PsiTreeUtil.findChildOfType(file, LuaStatement::class.java))
        return LuaLiteralBranches.of(statement) as LuaLiteralBranches.If
    }

    private fun assertBranchVerdicts(source: String, expected: List<Verdict>) {
        val branches = analyzeIf(source)
        assertEquals(expected, branches.branches.map { it.verdict })
        assertNull(branches.blockThatAlwaysRuns)
        assertEquals(listOf("flag"), branches.conditionsEvaluatedOnEveryLoad.map { it.text })
    }
}
