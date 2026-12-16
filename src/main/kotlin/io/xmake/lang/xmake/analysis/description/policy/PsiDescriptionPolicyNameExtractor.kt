package io.xmake.lang.xmake.analysis.description.policy

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.calls.isDirectGlobalCall
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals

object PsiDescriptionPolicyNameExtractor {

    private val SET_POLICY_CALL_NAMES = setOf("set_policy")

    fun isFirstPolicyNameArgument(element: PsiElement): Boolean {
        val string = element as? LuaString
            ?: PsiTreeUtil.getParentOfType(element, LuaString::class.java, false)
            ?: return false
        val call = PsiTreeUtil.getParentOfType(string, LuaFunctionCall::class.java) ?: return false
        if (!call.isDirectGlobalCall(SET_POLICY_CALL_NAMES)) {
            return false
        }
        val firstArgument = call.arguments.firstOrNull() ?: return false
        // A literal nested in a concatenation or a table is only part of the value.
        return firstArgument.textRange == string.textRange
    }

    fun staticPolicyName(element: PsiElement): String? {
        if (!isFirstPolicyNameArgument(element)) {
            return null
        }
        val string = element as? LuaString
            ?: PsiTreeUtil.getParentOfType(element, LuaString::class.java, false)
            ?: return null
        return LuaStaticStringLiterals.contentText(string)?.takeIf(String::isNotBlank)
    }
}
