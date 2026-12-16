package io.xmake.lang.xmake.analysis.resolution.member

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.lookup.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

/**
 * Member visibility depends on the project catalog and the lookup context.
 */
class XMakeCallKnownnessRulesTest : XMakeTestCase() {

    fun testDetectsKnownQualifiedMemberCalls() {
        val api = project.xmakeApi

        assertTrue(
            XMakeMemberCallResolver.isMemberVisible(
                api,
                QualifiedApiSelector.ModuleFunction(modulePath = ModulePath("path"), functionName = "join"),
                ApiLookupView.SCRIPT_GLOBAL_ROOT
            )
        )
        assertTrue(
            XMakeMemberCallResolver.isMemberVisible(
                api,
                QualifiedApiSelector.InstanceMethod(instanceType = InstanceType("target"), methodName = "add"),
                ApiLookupView.SCRIPT_GLOBAL_ROOT
            )
        )
    }

    fun testSeparatesMemberCallKindFromCatalogKnownness() {
        val api = project.xmakeApi

        assertFalse(
            XMakeMemberCallResolver.isMemberVisible(
                api,
                QualifiedApiSelector.InstanceMethod(
                    instanceType = InstanceType("target"),
                    methodName = "missing_member"
                ),
                ApiLookupView.SCRIPT_GLOBAL_ROOT
            )
        )
    }
}
