package io.xmake.lang.lua.psi.shape

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaExpressionList
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaFunctionDefinition
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves

object LuaCallArgumentShapes {
    fun firstArgumentDisplayText(call: LuaFunctionCall): String? =
        call.arguments.firstOrNull()?.let { argument ->
            LuaStaticStringLiterals.contentText(argument) ?: argument.text
        }

    fun firstStaticStringArgument(call: LuaFunctionCall): String? =
        call.arguments.firstOrNull()?.let(LuaStaticStringLiterals::contentText)

    fun hasFunctionBodyArgument(call: LuaFunctionCall): Boolean =
        call.arguments.any(::containsFunctionBody)

    fun hasArgumentWhoseFirstFunctionBodyIs(call: LuaFunctionCall, functionBody: LuaFunctionBody): Boolean =
        call.arguments.any { argument ->
            PsiTreeUtil.findChildOfType(argument, LuaFunctionBody::class.java) == functionBody
        }

    fun argumentKind(call: LuaFunctionCall, index: Int): LuaCallArgumentKind? =
        call.arguments.getOrNull(index)?.toArgumentKind()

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

    private fun PsiElement.toArgumentKind(): LuaCallArgumentKind =
        when {
            LuaStaticStringLiterals.contentText(this) != null -> LuaCallArgumentKind.STRING
            LuaStaticTableConstructors.table(this) != null -> LuaCallArgumentKind.TABLE
            staticFunctionBody() != null -> LuaCallArgumentKind.FUNCTION
            else -> LuaCallArgumentKind.DYNAMIC
        }

    private fun PsiElement.staticFunctionBody(): LuaFunctionBody? {
        if (this is LuaFunctionBody) {
            return this
        }

        val functionDefinition = PsiTreeUtil.getChildOfType(this, LuaFunctionDefinition::class.java) ?: return null
        return PsiTreeUtil.getChildOfType(functionDefinition, LuaFunctionBody::class.java)
    }
}

/** A function literal passed as an argument, excluding functions inside fields or indices. */
internal fun LuaFunctionBody.directArgumentList(): LuaArgs? {
    val definition = parent as? LuaFunctionDefinition ?: return null
    val argument = definition.parent as? LuaExpression ?: return null
    var container = argument.parent
    // Parentheses preserve the function value. An index or a call on that value does not.
    while (container !is LuaExpressionList) {
        if (container.firstChild?.text != "(" || container.lastChild?.text != ")") return null
        val grouped = container.parent as? LuaExpression ?: return null
        container = grouped.parent
    }
    return container.parent as? LuaArgs
}

internal fun LuaFunctionBody.argumentCall(): LuaFunctionCall? =
    directArgumentList()?.parent as? LuaFunctionCall
