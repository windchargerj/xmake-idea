package io.xmake.lang.lua.analysis

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches.Verdict
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaReturnStatement
import io.xmake.lang.lua.psi.LuaStatement

/** Include this statement and its return expressions, then stop. A nested function owns its return. */
internal fun LuaBlock.returningStatement(): PsiElement? = CachedValuesManager.getCachedValue(this) {
    val statement = children.firstOrNull {
        ProgressManager.checkCanceled()
        it is LuaReturnStatement || it is LuaStatement && it.alwaysReturns()
    }
    CachedValueProvider.Result.create(statement, containingFile)
}

private fun LuaStatement.alwaysReturns(): Boolean {
    // Only do, if and loops have a direct block. Function definitions have a function body.
    val block = PsiTreeUtil.getChildOfType(this, LuaBlock::class.java) ?: return false
    return when (val flow = LuaLiteralBranches.of(this)) {
        LuaLiteralBranches.Unconditional -> block.returningStatement() != null
        LuaLiteralBranches.Uncertain -> false
        is LuaLiteralBranches.If -> !flow.canSkipAll && flow.branches.all {
            it.verdict == Verdict.NEVER || it.block.returningStatement() != null
        }
    }
}

/** Editor queries can visit code outside any execution trace. Keep possible paths. */
internal fun PsiElement.isUnreachable(): Boolean {
    var child = this
    while (child !is LuaChunk) {
        val parent = child.parent ?: break
        when (parent) {
            is LuaBlock -> {
                val last = parent.returningStatement()
                if (last != null && child.textOffset >= last.textRange.endOffset) return true
            }
            is LuaExpression if child is LuaExpression -> {
                if (child.operandEvaluation() == Verdict.NEVER) return true
            }
            is LuaStatement if (child is LuaBlock || child is LuaExpression) -> {
                val flow = LuaLiteralBranches.of(parent) as? LuaLiteralBranches.If
                for (branch in flow?.branches.orEmpty()) {
                    if (branch.block == child && branch.verdict == Verdict.NEVER) return true
                    if (branch.condition == child && branch.conditionVerdict == Verdict.NEVER) return true
                }
            }
        }
        child = parent
    }
    return false
}
