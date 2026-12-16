package io.xmake.lang.xmake.analysis.description.project

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches
import io.xmake.lang.lua.analysis.LuaNameVisibility
import io.xmake.lang.lua.psi.LuaBlock
import io.xmake.lang.lua.psi.LuaChunk
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaStatement

/**
 * Static candidates include uncertain branches and loops but exclude function bodies.
 * [DescriptionExecutionTrace] follows calls and records only writes known to execute.
 */
internal object DescriptionGlobals {

    /** Top-level global writes outside function bodies and provably unreachable branches. */
    fun byName(psi: PsiFile): Map<String, PsiElement> =
        PsiTreeUtil.findChildrenOfType(psi, LuaStatement::class.java).asSequence()
            .filter { PsiTreeUtil.getParentOfType(it, LuaFunctionBody::class.java) == null }
            .filterNot(::isDefinitelyNotExecuted)
            .flatMap { LuaNameVisibility.environmentWrites(it) }
            .sortedBy { it.textOffset }
            .associateBy { it.name }

    /** Whether an enclosing if branch is proven unreachable. */
    fun isDefinitelyNotExecuted(element: PsiElement): Boolean {
        var current: PsiElement? = element
        while (current != null && current !is LuaChunk) {
            val block = current as? LuaBlock
            val statement = block?.parent as? LuaStatement
            if (statement != null) {
                val flow = LuaLiteralBranches.of(statement) as? LuaLiteralBranches.If
                if (flow?.branches?.any { it.block == block && it.verdict == LuaLiteralBranches.Verdict.NEVER } == true) {
                    return true
                }
            }
            current = current.parent
        }
        return false
    }
}
