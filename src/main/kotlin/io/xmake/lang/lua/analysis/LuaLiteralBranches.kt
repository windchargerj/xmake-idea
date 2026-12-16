package io.xmake.lang.lua.analysis

import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement

/** Reachability keeps possible branches. The execution trace keeps only guaranteed ones. */
internal sealed interface LuaLiteralBranches {

    data object Unconditional : LuaLiteralBranches

    /** Both loops (including repeat) and unpaired branches are treated conservatively. */
    data object Uncertain : LuaLiteralBranches

    data class If(val branches: List<Branch>, val canSkipAll: Boolean) : LuaLiteralBranches {

        val blockThatAlwaysRuns: LuaBlock?
            get() = branches.singleOrNull { it.verdict == Verdict.ALWAYS }?.block

        // The first possible branch must still evaluate its condition. Later tests may be skipped.
        val conditionsEvaluatedOnEveryLoad: List<PsiElement>
            get() = branches.mapNotNull { if (it.conditionVerdict == Verdict.ALWAYS) it.condition else null }
    }

    enum class Verdict { ALWAYS, MAYBE, NEVER }

    data class Branch(
        /** Null for an `else` or a missing condition during recovery. */
        val condition: PsiElement?,
        val block: LuaBlock,
        val verdict: Verdict,
        /** A condition can run even when its block never does. */
        val conditionVerdict: Verdict,
    )

    companion object {

        fun of(statement: LuaStatement): LuaLiteralBranches {
            val first = LuaPsiVisibleLeaves.firstWithin(statement) ?: return Unconditional
            return when (first.text) {
                "if" -> ofIf(statement)
                "while", "for", "repeat" -> Uncertain
                else -> Unconditional
            }
        }

        private fun ofIf(statement: LuaStatement): LuaLiteralBranches {
            val children = statement.children.asSequence().filterNot { it is PsiComment }.iterator()
            val branches = mutableListOf<Branch>()
            var fallthrough = Verdict.ALWAYS
            for (keyword in children) {
                val isElse = when (keyword.text) {
                    "if", "elseif" -> false
                    "else" -> true
                    else -> continue
                }
                val (condition, block) = readBranch(children, isElse) ?: break

                val reached = fallthrough
                val truth = if (isElse) true else condition?.literalTruth()
                val verdict = when {
                    reached == Verdict.NEVER || truth == false -> Verdict.NEVER
                    truth == true -> {
                        fallthrough = Verdict.NEVER
                        reached
                    }
                    else -> {
                        fallthrough = Verdict.MAYBE
                        Verdict.MAYBE
                    }
                }
                branches += Branch(condition, block, verdict, conditionVerdict = reached)
            }
            if (branches.isEmpty()) return Uncertain
            return If(branches, canSkipAll = fallthrough != Verdict.NEVER)
        }

        /** Consume one branch through its block, leaving the next keyword for the outer loop. */
        private fun readBranch(children: Iterator<PsiElement>, isElse: Boolean): Pair<PsiElement?, LuaBlock>? {
            var condition: PsiElement? = null
            if (!isElse) {
                for (child in children) {
                    // Without `then`, recovery may have mistaken unrelated tokens for the condition.
                    if (child is LuaBlock) return null to child
                    if (child.text == "then") break
                    condition = child
                }
            }
            for (child in children) {
                if (child is LuaBlock) return condition to child
            }
            return null
        }
    }
}
