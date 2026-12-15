package io.xmake.lang.intellij.project

import com.intellij.openapi.components.service
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.project.XMakeProjectSemantics
import io.xmake.lang.xmake.analysis.project.xmakeApi

class XMakeApiServiceTest : XMakeTestCase() {

    fun testTheAnalysisOfAProjectIsTheOneServiceRegisteredForIt() {
        val registered = project.service<XMakeProjectSemantics>()

        assertSame(registered, project.xmakeApi)
        assertTrue(registered is XMakeApi)
    }
}
