package io.xmake.lang.xmake.analysis.resolution.member

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.scopes.model.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.analysis.lookup.QualifiedApiSelector
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

/**
 * Member visibility depends on the project catalog and the lookup context.
 */
class XMakeCallKnownnessRulesTest : XMakeTestCase() {

    fun testDetectsKnownQualifiedMemberCalls() {
        assertTrue(
            XMakeMemberCallResolver.isMemberVisible(
                project.xmakeAnalysis.catalog,
                project.xmakeAnalysis.modules,
                QualifiedApiSelector.ModuleFunction(modulePath = ModulePath("path"), functionName = "join"),
                ApiLookupView.SCRIPT_GLOBAL_ROOT
            )
        )
        assertTrue(
            XMakeMemberCallResolver.isMemberVisible(
                project.xmakeAnalysis.catalog,
                project.xmakeAnalysis.modules,
                QualifiedApiSelector.InstanceMethod(instanceType = InstanceType("target"), methodName = "add"),
                ApiLookupView.SCRIPT_GLOBAL_ROOT
            )
        )
    }

    fun testSeparatesMemberCallKindFromCatalogKnownness() {
        assertFalse(
            XMakeMemberCallResolver.isMemberVisible(
                project.xmakeAnalysis.catalog,
                project.xmakeAnalysis.modules,
                QualifiedApiSelector.InstanceMethod(
                    instanceType = InstanceType("target"),
                    methodName = "missing_member"
                ),
                ApiLookupView.SCRIPT_GLOBAL_ROOT
            )
        )
    }
}
