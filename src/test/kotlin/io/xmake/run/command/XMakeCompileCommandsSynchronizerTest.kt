package io.xmake.run.command

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.components.service
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.xmake.project.XMakeInfoChange
import io.xmake.project.XMakeInfoManager
import io.xmake.project.profile.XMakeBuildProfileManager

/** The compile-commands refresh runs `xmake config`, which loads the project's description:
 *  an untrusted project schedules nothing, whichever trigger asks, and trust schedules the
 *  open-time refresh the project skipped. */
class XMakeCompileCommandsSynchronizerTest : BasePlatformTestCase() {

    private lateinit var synchronizer: XMakeCompileCommandsSynchronizer

    override fun setUp() {
        super.setUp()
        // The framework keeps the project, and with it this service, between the tests of
        // the class; the service owns its own lifetime, so no test registers a disposal.
        synchronizer = project.service<XMakeCompileCommandsSynchronizer>()
    }

    fun testAnUntrustedProjectSchedulesNoCompileCommandsRefresh() {
        val property = TrustedProjects.TRUST_HEADLESS_DISABLED_PROPERTY
        val previous = System.setProperty(property, "false")
        try {
            TrustedProjects.setProjectTrusted(project, false)
            val asked = synchronizer.refreshesAskedForCount

            synchronizer.scheduleInitialRefresh()
            synchronizer.scheduleRefresh()
            // The toolkit detection at project open cascades through the info topic.
            project.messageBus.syncPublisher(XMakeInfoManager.TOPIC).cachesChanged(XMakeInfoChange.TOOLKIT)
            project.messageBus.syncPublisher(XMakeBuildProfileManager.TOPIC).profilesChanged()
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

            assertEquals(asked, synchronizer.refreshesAskedForCount)
        } finally {
            if (previous == null) System.clearProperty(property) else System.setProperty(property, previous)
            TrustedProjects.setProjectTrusted(project, true)
        }
    }

    fun testTrustSchedulesTheRefreshTheUntrustedProjectSkipped() {
        val property = TrustedProjects.TRUST_HEADLESS_DISABLED_PROPERTY
        val previous = System.setProperty(property, "false")
        try {
            TrustedProjects.setProjectTrusted(project, false)
            val asked = synchronizer.refreshesAskedForCount

            synchronizer.scheduleInitialRefresh()
            assertEquals(asked, synchronizer.refreshesAskedForCount)

            TrustedProjects.setProjectTrusted(project, true)
            assertEquals(asked + 1, synchronizer.refreshesAskedForCount)
        } finally {
            if (previous == null) System.clearProperty(property) else System.setProperty(property, previous)
            TrustedProjects.setProjectTrusted(project, true)
        }
    }
}
