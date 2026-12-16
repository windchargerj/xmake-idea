package io.xmake.lang.lua.analysis

import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches.Verdict
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaStatement

/** Can this write supply a read in the same invocation? A local is fresh on each entry to its block. */
internal fun LuaStatement.writeEffectAt(offset: Int, binding: LuaIdentifier? = null): Verdict {
    // Every initializer, including the last one in a swap, reads the preceding values.
    var effect = if (textRange.endOffset <= offset) Verdict.ALWAYS else Verdict.NEVER
    var block = parent as? LuaBlock
    while (block != null) {
        val owner = block.parent as? LuaStatement ?: break
        if (binding != null && PsiTreeUtil.isAncestor(owner, binding, false)) break
        val inside = block.textRange.containsOffset(offset)
        when (val flow = LuaLiteralBranches.of(owner)) {
            LuaLiteralBranches.Unconditional -> Unit
            LuaLiteralBranches.Uncertain -> {
                // A later write, even in a sibling branch, may have run in an earlier iteration.
                if (owner.textOffset < offset && (!inside || effect == Verdict.NEVER)) effect = Verdict.MAYBE
            }
            is LuaLiteralBranches.If -> if (!inside) {
                val branch = flow.branches.firstOrNull { it.block == block }
                when {
                    branch?.verdict == Verdict.NEVER -> return Verdict.NEVER
                    owner.textRange.containsOffset(offset) -> effect = Verdict.NEVER
                    branch?.verdict != Verdict.ALWAYS && effect == Verdict.ALWAYS -> effect = Verdict.MAYBE
                }
            }
        }
        block = owner.parent as? LuaBlock
    }
    return effect
}
