package io.xmake.lang.xmake.analysis.resolution.identifier

import com.intellij.openapi.application.ReadAction
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.resolution.member.XMakeMemberCallResolver
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePath

internal fun LuaIdentifier.qualifiedApiSelector(context: ApiLookupView): QualifiedApiSelector? =
    ReadAction.computeBlocking<QualifiedApiSelector?, RuntimeException> {
        val call = qualifiedMemberCall(context) ?: return@computeBlocking null

        XMakeMemberCallResolver.resolveDirectMemberCall(this, context)
            ?.selector
            ?.let { return@computeBlocking it }

        visibleModuleFunctionSelector(call, context)
    }

/** The module function [call] names when its receiver is not locally bound and its receiver
 *  path is a module visible here. */
internal fun LuaIdentifier.visibleModuleFunctionSelector(
    call: QualifiedMemberCall,
    context: ApiLookupView
): QualifiedApiSelector? {
    if (call.receiverSymbol is VisibleSymbol.Local) return null
    val file = containingFile as? XMakeFile
    if (!project.xmakeApi.isVisibleModule(call.receiverPath, context, file, this)) return null
    return QualifiedApiSelector.ModuleFunction(
        modulePath = ModulePath(call.receiverPath),
        functionName = call.memberName
    )
}
