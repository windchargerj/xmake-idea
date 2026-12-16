package io.xmake.lang.lua.psi

import com.intellij.lang.ASTNode
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.antlr.intellij.adaptor.psi.ANTLRPsiNode

class LuaArgs(node: ASTNode) : ANTLRPsiNode(node) {

    /** A name immediately before this group, as in `t:run(x)`. Indexed values,
     *  parenthesized expressions and the result of a previous call have no such name. */
    val calledFunction: LuaIdentifier?
        get() = PsiTreeUtil.skipWhitespacesAndCommentsBackward(this) as? LuaIdentifier

    /** The three alternatives of Lua's `args` rule. Nested calls own their own lists. */
    val arguments: List<PsiElement>
        get() = PsiTreeUtil.getChildOfType(this, LuaExpressionList::class.java)?.getExpressions()
            ?: PsiTreeUtil.getChildOfType(this, LuaTableConstructor::class.java)?.let(::listOf)
            ?: PsiTreeUtil.getChildOfType(this, LuaString::class.java)?.let(::listOf)
            ?: emptyList()
}
