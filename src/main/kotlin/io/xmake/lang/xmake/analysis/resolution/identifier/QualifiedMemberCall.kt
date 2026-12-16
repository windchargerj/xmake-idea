package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.lua.analysis.calls.LuaCallChain
import io.xmake.lang.lua.analysis.calls.LuaCallChainDetector
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.symbol.visible.VisibleSymbol
import io.xmake.lang.xmake.analysis.symbol.visible.resolution.VisibleSymbolResolver

/** The receiver and member name of the `receiver.member` call the identifier names, with what
 *  the receiver's name binds to. Null when the identifier is not the member being called. */
internal data class QualifiedMemberCall(
    val receiver: LuaIdentifier,
    val receiverSymbol: VisibleSymbol?,
    val receiverPath: String,
    val memberName: String,
    val memberSeparator: String?
)

internal fun LuaIdentifier.qualifiedMemberCall(context: ApiLookupView): QualifiedMemberCall? =
    LuaCallChainDetector.resolve(this)?.qualifiedMemberCall(this, context)

internal fun LuaCallChain.qualifiedMemberCall(identifier: LuaIdentifier, context: ApiLookupView): QualifiedMemberCall? {
    if (targetIdentifier !== identifier) return null
    val receiver = identifiers.first()
    return QualifiedMemberCall(
        receiver = receiver,
        receiverSymbol = VisibleSymbolResolver.resolve(receiver, context),
        receiverPath = pathSegments.dropLast(1).joinToString("."),
        memberName = pathSegments.last(),
        memberSeparator = separators.lastOrNull()
    )
}
