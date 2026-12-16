package io.xmake.lang.xmake.analysis.resolution.identifier

import io.xmake.lang.lua.analysis.calls.LuaCallChain
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.inference.receiver.MemberReceiverTypeInference
import io.xmake.lang.xmake.analysis.lookup.VisibleSymbol
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView

/** The receiver and member name of the `receiver.member` call the identifier names, with what
 *  the receiver's name binds to. Null when the identifier is not the member being called. */
internal data class QualifiedMemberCall(
    val receiver: LuaIdentifier,
    val receiverSymbol: VisibleSymbol?,
    val receiverPath: String,
    val memberName: String,
    val memberSeparator: String
)

internal fun LuaCallChain.qualifiedMemberCall(identifier: LuaIdentifier, context: ApiLookupView): QualifiedMemberCall? {
    if (targetIdentifier !== identifier) return null
    val receiver = identifiers.first()
    return QualifiedMemberCall(
        receiver = receiver,
        receiverSymbol = MemberReceiverTypeInference.receiverSymbol(receiver, context),
        receiverPath = pathSegments.dropLast(1).joinToString("."),
        memberName = pathSegments.last(),
        memberSeparator = separators.last()
    )
}
