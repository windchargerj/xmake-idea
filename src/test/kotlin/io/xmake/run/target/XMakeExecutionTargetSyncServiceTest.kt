package io.xmake.run.target

import com.intellij.execution.DefaultExecutionTarget
import com.intellij.execution.ExecutionTargetManager
import com.intellij.execution.RunManager
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.project.XMakeInfoManager
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.profile.xmakeBuildProfiles
import io.xmake.run.XMakeProfileRunConfiguration
import io.xmake.run.XMakeRunConfigurationType
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** The configure a target change dispatches runs `xmake config`, which loads the project's
 *  description: an untrusted project runs none, and trust runs the configure for the target
 *  the project is on. The startup reconciliation itself runs no configure in either state. */
class XMakeExecutionTargetSyncServiceTest : BasePlatformTestCase() {

    private val configureFailures = CopyOnWriteArrayList<Notification>()
    private lateinit var first: XMakeBuildProfile
    private lateinit var second: XMakeBuildProfile

    override fun setUp() {
        super.setUp()
        project.messageBus.connect(testRootDisposable).subscribe(
            Notifications.TOPIC,
            object : Notifications {
                override fun notify(notification: Notification) {
                    if (notification.title.startsWith("Configure failed for profile")) {
                        configureFailures += notification
                    }
                }
            },
        )
        first = XMakeBuildProfile(id = "profileOne", name = "One")
        second = XMakeBuildProfile(id = "profileTwo", name = "Two")
        project.xmakeBuildProfiles.replaceProfiles(listOf(first, second))
        val runManager = RunManager.getInstance(project)
        val settings = runManager.createConfiguration("xmake", XMakeRunConfigurationType.getInstance().factory)
        runManager.addConfiguration(settings)
        runManager.selectedConfiguration = settings
        // The previous test's active target would answer this test's startup reconciliation.
        ExecutionTargetManager.getInstance(project).setActiveTarget(DefaultExecutionTarget.INSTANCE)
        val startup = startSynchronizer()
        assertTrue("target synchronizer did not finish startup", awaitStartupTarget(startup, first))
        assertEquals(first.id, (settings.configuration as XMakeProfileRunConfiguration).preferredBuildProfileId)
        configureFailures.clear()
    }

    override fun tearDown() {
        try {
            TrustedProjects.setProjectTrusted(project, true)
        } finally {
            super.tearDown()
        }
    }

    fun testAnUntrustedProjectRunsNoConfigureForATargetChange() {
        setUntrusted {
            fireTargetChanged(second)
            awaitQuiet()

            assertTrue(configureFailures.isEmpty())
        }
    }

    /** The configure that was skipped waits for the target the project stayed on, and trust
     *  runs it once for that target. */
    fun testTrustRunsTheConfigureTheUntrustedProjectSkipped() {
        setUntrusted {
            fireTargetChanged(second)
            awaitQuiet()
            assertTrue(configureFailures.isEmpty())

            ExecutionTargetManager.getInstance(project).setActiveTarget(targetOf(second))
            TrustedProjects.setProjectTrusted(project, true)

            assertEquals(1, awaitConfigureFailure("Two"))
        }
    }

    /** A target change in a trusted project configures as before. */
    fun testATrustedProjectRunsTheConfigureForATargetChange() {
        val info = XMakeInfoManager.getInstance(project)
        val checks = info.refusalsAskedForCount
        ExecutionTargetManager.getInstance(project).setActiveTarget(targetOf(second))
        val configuration = RunManager.getInstance(project).selectedConfiguration!!.configuration as XMakeProfileRunConfiguration
        assertEquals(second.id, configuration.preferredBuildProfileId)
        assertTrue("the newly selected installation needs a version check", info.refusalsAskedForCount > checks)

        assertEquals(1, awaitConfigureFailure("Two"))
        fireTargetChanged(second)
        awaitQuiet()
        assertEquals("a repeated target event must not reconfigure", 1, configureFailures.size)
    }

    /** A fresh instance per test: the target change state lives in the synchronizer, and a
     *  test must not answer for what an earlier one decided. */
    private fun startSynchronizer(): Job {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        Disposer.register(testRootDisposable) { scope.cancel() }
        val service = XMakeExecutionTargetSyncService(project, scope)
        project.registerOrReplaceServiceInstance(XMakeExecutionTargetSyncService::class.java, service, testRootDisposable)
        return requireNotNull(service.start())
    }

    private fun awaitStartupTarget(startup: Job, profile: XMakeBuildProfile): Boolean {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            val target = ExecutionTargetManager.getActiveTarget(project) as? XMakeBuildProfileExecutionTarget
            if (startup.isCompleted && !startup.isCancelled && target?.profileId == profile.id) return true
            Thread.sleep(20)
        }
        return false
    }

    private fun fireTargetChanged(profile: XMakeBuildProfile) {
        project.messageBus.syncPublisher(ExecutionTargetManager.TOPIC).activeTargetChanged(targetOf(profile))
    }

    private fun targetOf(profile: XMakeBuildProfile): XMakeBuildProfileExecutionTarget =
        XMakeBuildProfileExecutionTarget(project, profile)

    private fun awaitConfigureFailure(profileName: String): Int {
        val deadline = System.currentTimeMillis() + 10_000
        while (configureFailures.isEmpty() && System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }
        return configureFailures.count { it.title == "Configure failed for profile '$profileName'" }
    }

    private fun awaitQuiet() {
        val deadline = System.currentTimeMillis() + 2_000
        while (System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }
    }

    private inline fun setUntrusted(block: () -> Unit) {
        val property = TrustedProjects.TRUST_HEADLESS_DISABLED_PROPERTY
        val previous = System.setProperty(property, "false")
        try {
            TrustedProjects.setProjectTrusted(project, false)
            block()
        } finally {
            if (previous == null) System.clearProperty(property) else System.setProperty(property, previous)
            TrustedProjects.setProjectTrusted(project, true)
        }
    }
}
