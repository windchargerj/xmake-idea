package io.xmake.lang.xmake.analysis.resolution.member

import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class MemberCallClassifierTest : TestCase() {

    fun testClassifiesReceiverTypeAndMemberAccess() {
        assertEquals(
            MemberCallKind.MODULE_MEMBER,
            MemberCallClassifier.classify(XMakeType.Module(ModulePath("path")), MemberAccess.DOT)
        )
        assertEquals(
            MemberCallKind.INSTANCE_METHOD,
            MemberCallClassifier.classify(XMakeType.Instance(InstanceType("target")), MemberAccess.COLON)
        )
    }

    fun testRejectsMismatchedReceiverTypeAndMemberAccess() {
        assertEquals(
            MemberCallKind.UNKNOWN,
            MemberCallClassifier.classify(XMakeType.Instance(InstanceType("target")), MemberAccess.DOT)
        )
        assertEquals(
            MemberCallKind.UNKNOWN,
            MemberCallClassifier.classify(XMakeType.Module(ModulePath("path")), MemberAccess.COLON)
        )
        assertEquals(
            MemberCallKind.UNKNOWN,
            MemberCallClassifier.classify(XMakeType.Module(ModulePath("path")), MemberAccess.UNKNOWN)
        )
    }
}
