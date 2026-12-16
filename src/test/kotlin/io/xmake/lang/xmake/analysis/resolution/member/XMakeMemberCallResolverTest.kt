package io.xmake.lang.xmake.analysis.resolution.member

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.context.domainState
import io.xmake.lang.xmake.analysis.resolution.MemberCallKind
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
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
        val context = ApiLookupView.fromState(identifier.domainState())

        val resolution = XMakeMemberCallResolver.resolveDirect(identifier, context)

        assertNotNull(resolution)
        assertEquals(MemberCallKind.MODULE_MEMBER, resolution?.callKind)
        assertTrue(resolution?.isVisible == true)
        assertEquals(XMakeOverlayIdentifierClassification.MODULE_CALL, resolution?.classification)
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
        val context = ApiLookupView.fromState(identifier.domainState())

        val resolution = XMakeMemberCallResolver.resolveDirect(identifier, context)

        assertNotNull(resolution)
        assertEquals(MemberCallKind.INSTANCE_METHOD, resolution?.callKind)
        assertTrue(resolution?.isVisible == true)
        assertEquals(XMakeOverlayIdentifierClassification.INSTANCE_METHOD, resolution?.classification)
        assertEquals(QualifiedApiSelector.InstanceMethod(InstanceType("target"), "name"), resolution?.selector)
    }
}
