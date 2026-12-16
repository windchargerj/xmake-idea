package io.xmake.lang.xmake.ide.completion.member

import io.xmake.lang.xmake.analysis.lookup.InferredValue
import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.resolution.memberReceiver
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class CompletionMemberTargetTest : TestCase() {

    fun testModuleResultPreservesQualifiedPathAndDynamicExports() {
        val core = XMakeType.Module(ModulePath("core"))
        val direct = CompletionMemberAccessAnalyzer.membersOf(
            InferredValue(core).memberReceiver("core.base", MemberAccess.DOT),
        )
        val imported = CompletionMemberAccessAnalyzer.membersOf(
            InferredValue(core.copy(hasUnknownMembers = true)).memberReceiver("alias.base", MemberAccess.DOT),
        )

        val builtin = direct as CompletionContext.MemberAccess.Module
        val alias = imported as CompletionContext.MemberAccess.Module
        assertEquals("core.base", builtin.receiver.path.value)
        assertEquals("core.base", alias.receiver.path.value)
        assertEquals(core, builtin.receiver.value.type)
        assertEquals(core.copy(hasUnknownMembers = true), alias.receiver.value.type)
    }

    fun testInstanceResultPreservesTypeName() {
        val target = InstanceType("target")
        val type = InferredValue(XMakeType.Instance(target))
        val method = type.memberReceiver("t", MemberAccess.COLON)
        val field = type.memberReceiver("t", MemberAccess.DOT)

        assertEquals(CompletionContext.MemberAccess.Instance(target), CompletionMemberAccessAnalyzer.membersOf(method))
        assertNull(CompletionMemberAccessAnalyzer.membersOf(field))
    }
}
