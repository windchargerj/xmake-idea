package io.xmake.lang.xmake.ide.completion.member

import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import junit.framework.TestCase

class CompletionMemberAccessResultFactoryTest : TestCase() {

    fun testModuleResultPreservesReceiverAndFallback() {
        val direct = CompletionMemberAccessResultFactory.moduleMemberAccessResult("core.base")
        val imported = CompletionMemberAccessResultFactory.importedModuleMemberAccessResult("core.base")

        assertEquals("core.base", direct.receiverPath)
        assertEquals(MemberCallKind.MODULE_MEMBER, direct.memberCallKind)
        assertFalse(direct.allowImportedModuleApiFallback)
        assertTrue(imported.allowImportedModuleApiFallback)
    }

    fun testInstanceResultPreservesTypeName() {
        val result = CompletionMemberAccessResultFactory.instanceMethodAccessResult("target")

        assertEquals("target", result.receiverPath)
        assertEquals(MemberCallKind.INSTANCE_METHOD, result.memberCallKind)
        assertFalse(result.allowImportedModuleApiFallback)
    }
}
