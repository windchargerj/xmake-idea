package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.language.XMakeFile
import io.xmake.lang.xmake.script.modules.ModulePath

internal fun LuaIdentifier.qualifiedApiSelector(context: ApiLookupView): QualifiedApiSelector? =
    IdentifierApiResolver(this, context).qualifiedApiSelector()

/** The module function [call] names when its receiver is not locally bound and its receiver
 *  path is a module visible here. */
internal fun LuaIdentifier.visibleModuleFunctionSelector(
    call: QualifiedMemberCall,
    context: ApiLookupView
): QualifiedApiSelector? {
    if (call.receiverSymbol is VisibleSymbol.LuaBinding) return null
    if (call.memberSeparator != ".") return null
    val file = containingFile as? XMakeFile
    if (!project.xmakeApi.isVisibleModule(call.receiverPath, context, file, this)) return null
    return QualifiedApiSelector.ModuleFunction(
        modulePath = ModulePath(call.receiverPath),
        functionName = call.memberName
    )
}
