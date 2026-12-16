package io.xmake.lang.xmake.analysis.description.policy

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.xmake.analysis.arguments.lookupUnqualifiedCall

object PsiDescriptionPolicyNameExtractor {

    fun isFirstPolicyNameArgument(element: PsiElement): Boolean = policyArgument(element) != null

    fun staticPolicyName(element: PsiElement): String? {
        val string = policyArgument(element) ?: return null
        return LuaStaticStringLiterals.contentText(string)?.takeIf(String::isNotBlank)
    }

    private fun policyArgument(element: PsiElement): LuaString? {
        val string = PsiTreeUtil.getParentOfType(element, LuaString::class.java, false) ?: return null
        val call = PsiTreeUtil.getParentOfType(string, LuaFunctionCall::class.java) ?: return null
        if (call.calleeName != "set_policy") return null
        // A literal nested in a concatenation or a table is only part of the value.
        if (call.arguments.firstOrNull()?.textRange != string.textRange) return null
        if (call.lookupUnqualifiedCall(requireDirectCall = true) == null) return null
        return string
    }
}
