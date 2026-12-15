package io.xmake.lang.xmake.analysis.resolution

import junit.framework.TestCase

class MemberAccessSeparatorTest : TestCase() {

    fun testASeparatorReadsAsTheAccessItAsksFor() {
        assertEquals(MemberAccess.DOT, ".".toMemberAccess())
        assertEquals(MemberAccess.COLON, ":".toMemberAccess())
    }

    fun testAnythingButASeparatorReadsAsUnknown() {
        assertEquals(MemberAccess.UNKNOWN, "::".toMemberAccess())
        assertEquals(MemberAccess.UNKNOWN, "target".toMemberAccess())
        assertEquals(MemberAccess.UNKNOWN, "".toMemberAccess())
    }
}
