package io.xmake.lang.lua.psi

import com.intellij.lang.ASTNode
import com.intellij.psi.PsiElement
import com.intellij.psi.ResolveState
import com.intellij.psi.scope.PsiScopeProcessor
import org.antlr.intellij.adaptor.psi.ANTLRPsiNode

class LuaFunctionBody(node: ASTNode) : ANTLRPsiNode(node) {
    override fun processDeclarations(
        processor: PsiScopeProcessor,
        state: ResolveState,
        lastParent: PsiElement?,
        place: PsiElement
    ): Boolean =
        LuaLexicalDeclarations.processFunctionBodyDeclarations(this, processor, state, lastParent, place)
}
