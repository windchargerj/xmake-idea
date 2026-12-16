package io.xmake.lang.lua.psi

import com.intellij.lang.ASTNode
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import org.antlr.intellij.adaptor.psi.ANTLRPsiNode

class LuaFunctionCall(node: ASTNode) : ANTLRPsiNode(node) {

    /** Lua groups a call chain into one node. In `a:b(x):c(y)` these are `(x)` and `(y)`. */
    val argumentLists: List<LuaArgs>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, LuaArgs::class.java)

    val firstArgumentList: LuaArgs?
        get() = PsiTreeUtil.getChildOfType(this, LuaArgs::class.java)

    /** The first invocation in the chain supplies both [calledFunction] and [arguments]. */
    val calledFunction: LuaIdentifier?
        get() = firstArgumentList?.calledFunction

    val calleeName: String?
        get() = calledFunction?.name

    val arguments: List<PsiElement>
        get() = firstArgumentList?.arguments.orEmpty()
}
