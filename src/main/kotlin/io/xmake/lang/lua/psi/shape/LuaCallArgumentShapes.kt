package io.xmake.lang.lua.psi.shape

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves

object LuaCallArgumentShapes {
    fun firstArgumentDisplayText(call: LuaFunctionCall): String? =
        call.arguments.firstOrNull()?.let { it.staticStringContent() ?: it.text }

    fun firstStaticStringArgument(call: LuaFunctionCall): String? =
        call.arguments.firstOrNull()?.staticStringContent()

    private fun PsiElement.staticStringContent(): String? {
        val value = directValue()
        if (value.literalKind() != LuaLiteralKind.STRING) return null
        return LuaStaticStringLiterals.contentText(value)
    }

    fun hasFunctionBodyArgument(call: LuaFunctionCall): Boolean =
        call.arguments.any(::containsFunctionBody)

    fun hasArgumentWhoseFirstFunctionBodyIs(call: LuaFunctionCall, functionBody: LuaFunctionBody): Boolean =
        call.arguments.any { argument ->
            PsiTreeUtil.findChildOfType(argument, LuaFunctionBody::class.java) == functionBody
        }

    internal fun argumentKind(call: LuaFunctionCall, index: Int): LuaLiteralKind? =
        call.arguments.getOrNull(index)?.literalKind()

    fun hasStableArgumentList(call: LuaFunctionCall): Boolean =
        call.firstArgumentList?.let(::hasStableArgumentList) ?: false

    fun hasStableArgumentList(args: LuaArgs): Boolean {
        val errorFree = PsiTreeUtil.processElements(args) { element ->
            ProgressManager.checkCanceled()
            element !is PsiErrorElement
        }
        if (!errorFree) return false

        val first = LuaPsiVisibleLeaves.firstWithin(args) ?: return false
        if (first.text != "(") return true // Lua also accepts a single string or table without parentheses.

        val last = LuaPsiVisibleLeaves.lastWithin(args) ?: return false
        return last.text == ")" && LuaPsiVisibleLeaves.previousWithin(last, args)?.text != ","
    }

    private fun containsFunctionBody(argument: PsiElement): Boolean =
        PsiTreeUtil.findChildOfType(argument, LuaFunctionBody::class.java) != null
}

/** A function literal passed as an argument, excluding functions inside fields or indices. */
internal fun LuaFunctionBody.directArgumentList(): LuaArgs? {
    val expressions = literalExpression()?.parent as? LuaExpressionList ?: return null
    return expressions.parent as? LuaArgs
}

internal fun LuaFunctionBody.argumentCall(): LuaFunctionCall? =
    directArgumentList()?.parent as? LuaFunctionCall
