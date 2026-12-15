package io.xmake.lang.xmake.analysis.resolution.member

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.context.PsiDomainContextQuery
import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.analysis.resolution.QualifiedApiSelector
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

class XMakeMemberCallResolverTest : XMakeTestCase() {

    fun testResolvesDirectModuleMemberCallThroughSharedResolver() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {alias = "j"})
                    j.enco<caret>de({})
                end)
            target_end()
            """.trimIndent()
        )
        val context = ApiLookupView.fromState(PsiDomainContextQuery.stateAt(identifier))

        val resolution = XMakeMemberCallResolver.resolveDirectMemberCall(identifier, context)

        assertNotNull(resolution)
        assertEquals(MemberCallKind.MODULE_MEMBER, resolution?.callKind)
        assertTrue(resolution?.isKnown == true)
        assertEquals(XMakeOverlayIdentifierClassification.MODULE_CALL, resolution?.knownXMakeOverlayKind)
        assertEquals(QualifiedApiSelector.ModuleFunction(ModulePath("core.base.json"), "encode"), resolution?.selector)
    }

    fun testResolvesDirectInstanceMethodCallThroughSharedResolver() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    target:na<caret>me()
                end)
            target_end()
            """.trimIndent()
        )
        val context = ApiLookupView.fromState(PsiDomainContextQuery.stateAt(identifier))

        val resolution = XMakeMemberCallResolver.resolveDirectMemberCall(identifier, context)

        assertNotNull(resolution)
        assertEquals(MemberCallKind.INSTANCE_METHOD, resolution?.callKind)
        assertTrue(resolution?.isKnown == true)
        assertEquals(XMakeOverlayIdentifierClassification.INSTANCE_METHOD, resolution?.knownXMakeOverlayKind)
        assertEquals(QualifiedApiSelector.InstanceMethod(InstanceType("target"), "name"), resolution?.selector)
    }
}
