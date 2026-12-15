package io.xmake.lang.lua.analysis.calls

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.lua.psi.LuaParameterList
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.lua.psi.LuaStatement
import io.xmake.lang.lua.psi.LuaVarargParameter

internal data class LuaCallbackParameterContext(
    val functionBody: LuaFunctionBody,
    val parameterIndex: Int
)

internal data class LuaCallbackCallContext(
    val calleeName: String,
    val anchor: PsiElement
)

internal object LuaCallbackContextResolver {

    fun resolveParameterContext(identifier: LuaIdentifier): LuaCallbackParameterContext? {
        val functionBody = PsiTreeUtil.getParentOfType(identifier, LuaFunctionBody::class.java)
        if (functionBody != null) {
            return parameterIndex(functionBody, identifier)
                ?.let { LuaCallbackParameterContext(functionBody = functionBody, parameterIndex = it) }
        }
        return recoverDetachedParameterContext(identifier)
    }

    fun resolveCallContext(functionBody: LuaFunctionBody): LuaCallbackCallContext? =
        resolveStrictCallContext(functionBody) ?: recoverDetachedCallContext(functionBody)

    private fun recoverDetachedParameterContext(identifier: LuaIdentifier): LuaCallbackParameterContext? {
        val statement = PsiTreeUtil.getParentOfType(identifier, LuaStatement::class.java) ?: return null
        val openParen = PsiTreeUtil.prevVisibleLeaf(identifier)
            ?.takeIf { it.text == "(" && PsiTreeUtil.isAncestor(statement, it, false) }
            ?: return null
        val functionKeyword = PsiTreeUtil.prevVisibleLeaf(openParen)
            ?.takeIf { it.text == "function" && PsiTreeUtil.isAncestor(statement, it, false) }
            ?: return null
        val functionBody = PsiTreeUtil.findChildOfType(statement, LuaFunctionBody::class.java)
            ?.takeIf { it.textOffset >= identifier.textRange.endOffset }
            ?: return null
        if (functionKeyword.textOffset > functionBody.textRange.startOffset) {
            return null
        }
        return LuaCallbackParameterContext(functionBody = functionBody, parameterIndex = 0)
    }

    private fun resolveStrictCallContext(functionBody: LuaFunctionBody): LuaCallbackCallContext? {
        val callbackCall = PsiTreeUtil.getParentOfType(functionBody, LuaFunctionCall::class.java) ?: return null
        val calleeName = callbackCall.calleeName ?: return null
        if (callbackCall.arguments.none { argument ->
                PsiTreeUtil.findChildOfType(argument, LuaFunctionBody::class.java) == functionBody
            }
        ) {
            return null
        }
        return LuaCallbackCallContext(calleeName = calleeName, anchor = callbackCall)
    }

    private fun recoverDetachedCallContext(functionBody: LuaFunctionBody): LuaCallbackCallContext? {
        val statement = PsiTreeUtil.getParentOfType(functionBody, LuaStatement::class.java) ?: return null
        val recoveryScope = statement.parent ?: statement
        val functionKeyword = recoveryFunctionKeyword(functionBody, statement) ?: return null
        val openParen = PsiTreeUtil.prevVisibleLeaf(functionKeyword)
            ?.takeIf { it.text == "(" && PsiTreeUtil.isAncestor(recoveryScope, it, false) }
            ?: return null
        val calleeIdentifier = PsiTreeUtil.prevVisibleLeaf(openParen)
            ?.let { leaf ->
                (leaf as? LuaIdentifier)
                    ?: PsiTreeUtil.getParentOfType(leaf, LuaIdentifier::class.java, false)
            }
            ?.takeIf { PsiTreeUtil.isAncestor(recoveryScope, it, false) }
            ?: return null

        val beforeCallee = PsiTreeUtil.prevVisibleLeaf(calleeIdentifier)
        if (beforeCallee?.text == "." || beforeCallee?.text == ":") {
            return null
        }
        return LuaCallbackCallContext(calleeName = calleeIdentifier.name, anchor = calleeIdentifier)
    }

    private fun recoveryFunctionKeyword(functionBody: LuaFunctionBody, statement: LuaStatement): PsiElement? =
        LuaPsiVisibleLeaves.firstWithin(functionBody)
            ?.takeIf { it.text == "function" }
            ?: LuaPsiVisibleLeaves.firstWithin(statement)
                ?.takeIf { it.text == "function" && it.textOffset <= functionBody.textRange.startOffset }

    private fun parameterIndex(functionBody: LuaFunctionBody, identifier: LuaIdentifier): Int? {
        val parameterList = PsiTreeUtil.findChildOfType(functionBody, LuaParameterList::class.java) ?: return null
        // The name Lua 5.5 gives the vararg names a table of the extra arguments, no position.
        val parameters = PsiTreeUtil.findChildrenOfType(parameterList, LuaIdentifier::class.java)
            .filterNot { PsiTreeUtil.getParentOfType(it, LuaVarargParameter::class.java) != null }
            .sortedBy { it.textOffset }
        return parameters.indexOfFirst { it == identifier }.takeIf { it >= 0 }
    }

}
