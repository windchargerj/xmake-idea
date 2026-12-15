package io.xmake.lang.lua.psi.shape

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves

internal object LuaDirectExpressionShapes {
    fun functionCall(expression: PsiElement): LuaFunctionCall? =
        when (expression) {
            is LuaFunctionCall -> expression
            is LuaExpression -> PsiTreeUtil.findChildrenOfType(expression, LuaFunctionCall::class.java)
                .singleOrNull { call -> hasSameVisibleLeafRange(expression, call) }

            else -> null
        }

    fun functionCallTarget(functionCall: LuaFunctionCall): LuaIdentifier? =
        functionCall.calledFunction

    fun identifierExpression(expression: PsiElement): LuaIdentifier? {
        if (expression is LuaIdentifier) {
            return expression
        }
        if (expression !is LuaExpression) {
            return null
        }
        if (PsiTreeUtil.findChildOfType(expression, LuaFunctionCall::class.java) != null) {
            return null
        }
        val identifiers = PsiTreeUtil.findChildrenOfType(expression, LuaIdentifier::class.java).toList()
        val identifier = identifiers.singleOrNull() ?: return null
        return identifier.takeIf { LuaPsiVisibleLeaves.isOnlyWithin(expression, it) }
    }

    private fun hasSameVisibleLeafRange(outer: PsiElement, inner: PsiElement): Boolean {
        val outerFirst = LuaPsiVisibleLeaves.firstWithin(outer) ?: return false
        val innerFirst = LuaPsiVisibleLeaves.firstWithin(inner) ?: return false
        return outerFirst == innerFirst &&
            LuaPsiVisibleLeaves.lastWithin(outer) == LuaPsiVisibleLeaves.lastWithin(inner)
    }
}
