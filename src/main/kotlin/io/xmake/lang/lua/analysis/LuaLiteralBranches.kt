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
            get() = buildList {
                for (branch in branches) {
                    branch.condition?.let { add(it) }
                    if (branch.verdict != Verdict.NEVER) break
                }
            }
    }

    enum class Verdict { ALWAYS, MAYBE, NEVER }

    data class Branch(
        /** Null for an `else` or a missing condition during recovery. */
        val condition: PsiElement?,
        val block: LuaBlock,
        val verdict: Verdict,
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

                // Lua literals are lowercase. `TRUE` is a variable, and a missing condition is unknown.
                val verdict = when {
                    fallthrough == Verdict.NEVER -> Verdict.NEVER
                    isElse || condition?.text == "true" -> {
                        val reached = fallthrough
                        fallthrough = Verdict.NEVER
                        reached
                    }
                    condition?.text == "false" || condition?.text == "nil" -> Verdict.NEVER
                    else -> {
                        fallthrough = Verdict.MAYBE
                        Verdict.MAYBE
                    }
                }
                branches += Branch(condition, block, verdict)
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
