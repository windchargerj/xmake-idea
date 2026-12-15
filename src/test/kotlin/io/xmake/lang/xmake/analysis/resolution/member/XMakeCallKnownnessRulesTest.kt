package io.xmake.lang.xmake.analysis.resolution.member

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.context.ApiLookupView
import io.xmake.lang.xmake.analysis.project.xmakeApi
import io.xmake.lang.xmake.analysis.resolution.QualifiedApiSelector
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath

/**
 * Project-backed knownness checks kept separate from pure call-shape classification.
 */
class XMakeCallKnownnessRulesTest : XMakeTestCase() {

    fun testDetectsKnownQualifiedMemberCalls() {
        val api = project.xmakeApi

        assertTrue(
            XMakeCallKnownnessRules.isQualifiedCallKnown(
                api,
                QualifiedApiSelector.ModuleFunction(modulePath = ModulePath("path"), functionName = "join"),
                ApiLookupView.SCRIPT_GLOBAL_ROOT
            )
        )
        assertTrue(
            XMakeCallKnownnessRules.isQualifiedCallKnown(
                api,
                QualifiedApiSelector.InstanceMethod(instanceType = InstanceType("target"), methodName = "add"),
                ApiLookupView.SCRIPT_GLOBAL_ROOT
            )
        )
    }

    fun testSeparatesMemberCallKindFromCatalogKnownness() {
        val api = project.xmakeApi

        assertFalse(
            XMakeCallKnownnessRules.isQualifiedCallKnown(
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
