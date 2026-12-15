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
import io.xmake.lang.xmake.analysis.arguments.XMakeApiParameter
import io.xmake.lang.xmake.analysis.arguments.XMakeApiSignatures

/** Ctrl+P inside an API call lists the call's parameters with the type xmake-docs
 *  gives each (`kind: string`), else the shape of the API's xmake type, and
 *  highlights the argument under the caret. */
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
        val parameters = XMakeCallParameters.of(argumentList)
        val parameter = XMakeApiSignatures.parameterAt(parameters, argument)
        context.setCurrentParameter(parameter?.let { chosen -> parameters.indexOfFirst { it === chosen } } ?: argument)
    }

    override fun updateUI(parameter: String, context: ParameterInfoUIContext) {
        context.setupUIComponentPresentation(parameter, 0, parameter.length, false, false, false, context.getDefaultParameterColor())
        context.setUIComponentEnabled(true)
    }

    /** The innermost call the caret is on: the one whose argument list or name
     *  holds it. */
    private fun callAt(file: PsiFile, offset: Int): LuaFunctionCall? =
        LuaPsiVisibleLeaves.atOffset(file, offset)
            ?.let { PsiTreeUtil.getParentOfType(it, LuaFunctionCall::class.java, false) }
            ?.takeIf { holdsCaret(it, offset) }

    /** Whether the caret at [offset] is on [call]: from its name to the end of
     *  its argument list. A list the user has not closed yet ends on the line
     *  break after its last argument, where the caret is on that argument still;
     *  a closed list ends at its `)`, and a caret on what follows is outside. */
    private fun holdsCaret(call: LuaFunctionCall, offset: Int): Boolean {
        val end = call.textRange.endOffset
        return call.textRange.contains(offset) ||
            (offset == end && PsiTreeUtil.getDeepestLast(call).text != ")")
    }

    /** The argument list of [call] the hint is about: the one holding the caret,
     *  else the call's own, for a caret on its name. */
    private fun argumentListAt(file: PsiFile, offset: Int, call: LuaFunctionCall): LuaArgs? {
        LuaPsiVisibleLeaves.atOffset(file, offset)
            ?.let { PsiTreeUtil.getParentOfType(it, LuaArgs::class.java, false) }
            ?.takeIf { PsiTreeUtil.isAncestor(call, it, false) }
            ?.let { return it }
        return PsiTreeUtil.findChildOfType(call, LuaArgs::class.java)
    }

    /** One entry per parameter of the API the argument list at the caret invokes, `kind: string`;
     *  empty when nothing is known about the callee (a user function), so no hint is shown. */
    private fun parametersAt(file: PsiFile, offset: Int, call: LuaFunctionCall): List<String> =
        argumentListAt(file, offset, call)?.let { list ->
            XMakeCallParameters.of(list).map(XMakeApiParameter::label)
        } ?: emptyList()
}
