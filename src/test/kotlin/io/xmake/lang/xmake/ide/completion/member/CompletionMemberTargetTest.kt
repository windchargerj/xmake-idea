package io.xmake.lang.xmake.ide.completion.member

import io.xmake.lang.xmake.analysis.resolution.MemberAccess
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.ide.completion.context.CompletionContext
import io.xmake.lang.xmake.ide.completion.site.MemberAccessSyntax
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class CompletionMemberTargetTest : TestCase() {

    fun testModuleResultPreservesReceiverAndFallback() {
        val syntax = MemberAccessSyntax("core.base", MemberAccess.DOT)
        val core = XMakeType.Module(ModulePath("core"))
        val direct = CompletionMemberAccessAnalyzer.membersOf(core, syntax)
        val imported = CompletionMemberAccessAnalyzer.membersOf(
            core.copy(hasUnknownMembers = true), MemberAccessSyntax("alias.base", MemberAccess.DOT),
        )

        assertEquals(CompletionContext.MemberAccess.Module("core.base", hasUnknownMembers = false), direct)
        assertEquals(CompletionContext.MemberAccess.Module("core.base", hasUnknownMembers = true), imported)
    }

    fun testInstanceResultPreservesTypeName() {
        val target = InstanceType("target")
        val type = XMakeType.Instance(target)
        val method = MemberAccessSyntax("t", MemberAccess.COLON)

        assertEquals(CompletionContext.MemberAccess.Instance(target), CompletionMemberAccessAnalyzer.membersOf(type, method))
        assertNull(CompletionMemberAccessAnalyzer.membersOf(type, method.copy(separator = MemberAccess.DOT)))
    }
}
