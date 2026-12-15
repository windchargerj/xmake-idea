package io.xmake.lang.xmake.analysis.resolution.member

import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.analysis.types.XMakeType

object MemberCallClassifier {

    fun classify(receiverType: XMakeType, memberAccess: MemberAccess): MemberCallKind =
        when {
            memberAccess == MemberAccess.DOT && receiverType is XMakeType.Module -> MemberCallKind.MODULE_MEMBER
            memberAccess == MemberAccess.COLON && receiverType is XMakeType.Instance -> MemberCallKind.INSTANCE_METHOD
            else -> MemberCallKind.UNKNOWN
        }
}
