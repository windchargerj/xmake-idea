package io.xmake.lang.lua.psi

import com.intellij.lang.ASTNode
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.antlr.intellij.adaptor.psi.ANTLRPsiNode

class LuaFunctionCall(node: ASTNode) : ANTLRPsiNode(node) {

    /** The function this call invokes: `set_kind` in `set_kind("binary")`, `fileconfig`
     *  in `target:fileconfig("a.c")`. The direct identifier before the first argument list,
     *  never one that names an inner call or another receiver expression. */
    val calledFunction: LuaIdentifier?
        get() {
            val argumentList = PsiTreeUtil.findChildOfType(this, LuaArgs::class.java) ?: return null
            return PsiTreeUtil.findChildrenOfType(this, LuaIdentifier::class.java)
                .asSequence()
                .filter { it.parent === this && it.textRange.endOffset <= argumentList.textRange.startOffset }
                .maxByOrNull { it.textOffset }
        }

    /** The name of the function this call invokes. */
    val calleeName: String?
        get() = calledFunction?.name

    val arguments: List<PsiElement>
        get() = PsiTreeUtil.findChildOfType(this, LuaArgs::class.java)?.arguments.orEmpty()
}
