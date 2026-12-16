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
        val parameters = parametersAt(call, context.offset)
        context.setItemsToShow(parameters.toTypedArray())
        return call.takeIf { parameters.isNotEmpty() }
    }

    override fun showParameterInfo(element: LuaFunctionCall, context: CreateParameterInfoContext) {
        val argumentList = argumentListAt(element, context.offset) ?: return
        context.showHint(element, argumentList.textRange.startOffset, this)
    }

    override fun findElementForUpdatingParameterInfo(context: UpdateParameterInfoContext): LuaFunctionCall? {
        val call = callAt(context.file, context.offset) ?: return null
        return call.takeIf { parametersAt(call, context.offset).isNotEmpty() }
    }

    override fun updateParameterInfo(owner: LuaFunctionCall, context: UpdateParameterInfoContext) {
        val argumentList = argumentListAt(owner, context.offset)
        val parameters = argumentList?.let(CallParameters::of)
        if (argumentList == null || parameters.isNullOrEmpty() || !holdsCaret(owner, context.offset)) {
            context.removeHint()
            return
        }
        // An array parameter is the one every argument after it is passed to.
        val argument = argumentList.arguments.count { it.textRange.endOffset < context.offset }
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

    // A name belongs to the group that follows it. At the end of an unfinished
    // call the last group still owns the caret.
    private fun argumentListAt(call: LuaFunctionCall, offset: Int): LuaArgs? =
        call.argumentLists.firstOrNull { args ->
            offset < args.textRange.endOffset ||
                (offset == args.textRange.endOffset && offset == call.textRange.endOffset)
        }

    private fun parametersAt(call: LuaFunctionCall, offset: Int): List<String> =
        argumentListAt(call, offset)?.let { list ->
            CallParameters.of(list).map(ApiParameter::label)
        } ?: emptyList()
}
