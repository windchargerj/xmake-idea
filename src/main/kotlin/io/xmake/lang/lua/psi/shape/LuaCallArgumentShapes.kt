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

    fun hasStableArgumentList(call: LuaFunctionCall): Boolean {
        val args = PsiTreeUtil.findChildOfType(call, LuaArgs::class.java) ?: return false
        var hasErrorElement = false
        PsiTreeUtil.processElements(args) { element ->
            ProgressManager.checkCanceled()
            if (element is PsiErrorElement) {
                hasErrorElement = true
                false
            } else {
                true
            }
        }
        if (hasErrorElement) {
            return false
        }

        val firstLeaf = LuaPsiVisibleLeaves.firstWithin(args) ?: return false
        if (firstLeaf.text != "(") {
            return true
        }
        val lastLeaf = LuaPsiVisibleLeaves.lastWithin(args) ?: return false
        if (lastLeaf.text != ")") {
            return false
        }
        return LuaPsiVisibleLeaves.previousWithin(lastLeaf, args)?.text != ","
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

        val functionDefinition = PsiTreeUtil.findChildOfType(this, LuaFunctionDefinition::class.java)
            ?.takeIf { text.trim() == it.text }
            ?: return null
        return PsiTreeUtil.findChildOfType(functionDefinition, LuaFunctionBody::class.java)
    }
}

/** The call this function is written directly as an argument of. */
internal fun LuaFunctionBody.argumentCall(): LuaFunctionCall? {
    var element: PsiElement = this
    while (true) {
        element = element.parent ?: return null
        when (element) {
            is LuaFunctionCall -> return element
            is LuaFunctionDefinition, is LuaExpression, is LuaExpressionList, is LuaArgs -> Unit
            else -> return null
        }
    }
}
