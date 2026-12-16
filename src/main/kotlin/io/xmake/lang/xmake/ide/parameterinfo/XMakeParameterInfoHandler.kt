package io.xmake.lang.xmake.ide.parameterinfo

import com.intellij.lang.parameterInfo.CreateParameterInfoContext
import com.intellij.lang.parameterInfo.ParameterInfoHandler
import com.intellij.lang.parameterInfo.ParameterInfoUIContext
import com.intellij.lang.parameterInfo.UpdateParameterInfoContext
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.psi.LuaArgs
import io.xmake.lang.lua.psi.LuaFunctionCall
import io.xmake.lang.lua.psi.LuaPsiVisibleLeaves
import io.xmake.lang.xmake.analysis.arguments.ApiParameter
import io.xmake.lang.xmake.analysis.arguments.ApiSignatures

/** Show the call signature and highlight the parameter under the caret. */
class XMakeParameterInfoHandler : ParameterInfoHandler<LuaFunctionCall, String> {

    override fun findElementForParameterInfo(context: CreateParameterInfoContext): LuaFunctionCall? {
        val call = callAt(context.file, context.offset) ?: return null
        val parameters = parametersAt(context.file, context.offset, call)
        context.setItemsToShow(parameters.toTypedArray())
        return call.takeIf { parameters.isNotEmpty() }
    }

    override fun showParameterInfo(element: LuaFunctionCall, context: CreateParameterInfoContext) {
        val argumentList = argumentListAt(context.file, context.offset, element) ?: return
        context.showHint(element, argumentList.textRange.startOffset, this)
    }

    override fun findElementForUpdatingParameterInfo(context: UpdateParameterInfoContext): LuaFunctionCall? {
        val call = callAt(context.file, context.offset) ?: return null
        return call.takeIf { parametersAt(context.file, context.offset, call).isNotEmpty() }
    }

    override fun updateParameterInfo(owner: LuaFunctionCall, context: UpdateParameterInfoContext) {
        val argumentList = argumentListAt(context.file, context.offset, owner)
        if (argumentList == null || !holdsCaret(owner, context.offset)) {
            context.removeHint()
            return
        }
        // An array parameter is the one every argument after it is passed to.
        val argument = argumentList.arguments.count { it.textRange.endOffset < context.offset }
        val parameters = CallParameters.of(argumentList)
        val parameter = ApiSignatures.parameterAt(parameters, argument)
        context.setCurrentParameter(parameter?.let { chosen -> parameters.indexOfFirst { it === chosen } } ?: argument)
    }

    override fun updateUI(parameter: String, context: ParameterInfoUIContext) {
        context.setupUIComponentPresentation(parameter, 0, parameter.length, false, false, false, context.getDefaultParameterColor())
        context.setUIComponentEnabled(true)
    }

    private fun callAt(file: PsiFile, offset: Int): LuaFunctionCall? =
        LuaPsiVisibleLeaves.atOffset(file, offset)
            ?.let { PsiTreeUtil.getParentOfType(it, LuaFunctionCall::class.java, false) }
            ?.takeIf { holdsCaret(it, offset) }

    // An unfinished call keeps its hint at the end of the last argument.
    private fun holdsCaret(call: LuaFunctionCall, offset: Int): Boolean {
        val end = call.textRange.endOffset
        return call.textRange.contains(offset) ||
            (offset == end && PsiTreeUtil.getDeepestLast(call).text != ")")
    }

    // Use the call arguments even when the caret is on the callee name.
    private fun argumentListAt(file: PsiFile, offset: Int, call: LuaFunctionCall): LuaArgs? {
        LuaPsiVisibleLeaves.atOffset(file, offset)
            ?.let { PsiTreeUtil.getParentOfType(it, LuaArgs::class.java, false) }
            ?.takeIf { PsiTreeUtil.isAncestor(call, it, false) }
            ?.let { return it }
        return PsiTreeUtil.findChildOfType(call, LuaArgs::class.java)
    }

    private fun parametersAt(file: PsiFile, offset: Int, call: LuaFunctionCall): List<String> =
        argumentListAt(file, offset, call)?.let { list ->
            CallParameters.of(list).map(ApiParameter::label)
        } ?: emptyList()
}
