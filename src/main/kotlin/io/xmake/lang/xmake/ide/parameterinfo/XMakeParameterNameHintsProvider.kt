package io.xmake.lang.xmake.ide.parameterinfo

import com.intellij.codeInsight.hints.HintInfo
import com.intellij.codeInsight.hints.InlayInfo
import com.intellij.codeInsight.hints.InlayParameterHintsProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.xmake.analysis.calls.InstancePropertyCall

/** The parameter each argument of an API call is passed to, `set_kind(kind: "binary")`.
 *  The hint text is the bare parameter name: the platform's default presentation adds the
 *  colon, so returning `kind:` here would render as a double colon. */
class XMakeParameterNameHintsProvider : InlayParameterHintsProvider {

    override fun getParameterHints(element: PsiElement, file: PsiFile): List<InlayInfo> {
        val call = element as? LuaFunctionCall ?: return emptyList()
        val argumentList = PsiTreeUtil.findChildOfType(call, LuaArgs::class.java) ?: return emptyList()
        val arguments = argumentList.arguments
        val parameters = XMakeCallParameters.of(argumentList).map { it.name }
        // `target:set("kind", "binary")` names the property first; the values come after it.
        val valuesStartAt = if (InstancePropertyCall.at(argumentList) != null) 1 else 0
        return (valuesStartAt until arguments.size)
            .filter { it < parameters.size && parameters[it] != REST }
            .filterNot { readsAsParameter(arguments[it], parameters[it]) }
            .map { InlayInfo(parameters[it], arguments[it].textRange.startOffset) }
    }

    override fun getHintInfo(element: PsiElement, file: PsiFile): HintInfo? {
        val call = element as? LuaFunctionCall ?: return null
        val argumentList = PsiTreeUtil.findChildOfType(call, LuaArgs::class.java) ?: return null
        val called = XMakeCallParameters.resolve(argumentList) ?: return null
        if (called.parameters.isEmpty()) return null
        return HintInfo.MethodInfo(called.apiName, called.parameters.map { it.name })
    }

    override fun getDefaultBlackList(): Set<String> = emptySet()

    /** An argument that is a callback reads as one, and an argument that is already the
     *  parameter's own name says it without a hint. */
    private fun readsAsParameter(argument: PsiElement, parameter: String): Boolean =
        argument.text == parameter || PsiTreeUtil.findChildOfType(argument, LuaFunctionBody::class.java) != null

    /** What xmake names the rest of a call's arguments; it says nothing worth drawing. */
    private val REST = "..."
}
