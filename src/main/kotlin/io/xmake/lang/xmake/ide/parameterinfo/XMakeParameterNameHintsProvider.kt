package io.xmake.lang.xmake.ide.parameterinfo

import com.intellij.codeInsight.hints.HintInfo
import com.intellij.codeInsight.hints.InlayInfo
import com.intellij.codeInsight.hints.InlayParameterHintsProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaFunctionBody
import io.xmake.lang.lua.psi.LuaFunctionCall

private const val UNNAMED_VARARG = "..."

/** The parameter each argument of an API call is passed to, `set_kind(kind: "binary")`.
 *  The hint text is the bare parameter name: the platform's default presentation adds the
 *  colon, so returning `kind:` here would render as a double colon. */
class XMakeParameterNameHintsProvider : InlayParameterHintsProvider {

    override fun getParameterHints(element: PsiElement, file: PsiFile): List<InlayInfo> {
        val argumentList = (element as? LuaFunctionCall)?.firstArgumentList ?: return emptyList()
        val signature = CallParameters.resolve(argumentList) ?: return emptyList()
        val arguments = argumentList.arguments
        val count = minOf(arguments.size, signature.parameters.size)
        return buildList {
            for (index in signature.firstValueIndex until count) {
                val name = signature.parameters[index].name
                val argument = arguments[index]
                if (name == UNNAMED_VARARG || readsAsParameter(argument, name)) continue
                add(InlayInfo(name, argument.textRange.startOffset))
            }
        }
    }

    override fun getHintInfo(element: PsiElement, file: PsiFile): HintInfo? {
        val argumentList = (element as? LuaFunctionCall)?.firstArgumentList ?: return null
        val signature = CallParameters.resolve(argumentList) ?: return null
        if (signature.parameters.isEmpty()) return null
        return HintInfo.MethodInfo(signature.name, signature.parameters.map { it.name })
    }

    override fun getDefaultBlackList(): Set<String> = emptySet()

    /** An argument that is a callback reads as one, and an argument that is already the
     *  parameter's own name says it without a hint. */
    private fun readsAsParameter(argument: PsiElement, parameter: String): Boolean =
        argument.text == parameter || PsiTreeUtil.findChildOfType(argument, LuaFunctionBody::class.java) != null
}
