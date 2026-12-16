package io.xmake.run.target

import com.intellij.execution.DefaultExecutionTarget
import com.intellij.execution.ExecutionTargetManager
import com.intellij.execution.RunManager
import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.TrustedProjectsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.xmake.project.ManualXMakeStartup
import io.xmake.project.XMakeInfoManager
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.profile.xmakeBuildProfiles
import io.xmake.run.XMakeProfileRunConfiguration
import io.xmake.run.XMakeRunConfigurationType
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** The configure a target change dispatches runs `xmake config`, which loads the project's
 *  description: an untrusted project runs none, and trust runs the configure for the target
 *  the project is on. The startup reconciliation itself runs no configure in either state. */
class XMakeExecutionTargetSyncServiceTest : BasePlatformTestCase() {

    private val configureFailures = CopyOnWriteArrayList<Notification>()
    private val first = XMakeBuildProfile(id = "profileOne", name = "One")
    private val second = XMakeBuildProfile(id = "profileTwo", name = "Two")
    private val serviceJob = SupervisorJob()
    private val lifetime = Disposer.newDisposable()
    private lateinit var configuration: XMakeProfileRunConfiguration

    override fun getProjectDescriptor(): LightProjectDescriptor = ManualXMakeStartup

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
        val profiles = project.xmakeBuildProfiles
        val originalProfiles = profiles.profiles
        val wasTrusted = TrustedProjects.isProjectTrusted(project)
        val runManager = RunManager.getInstance(project)
        val originalConfiguration = runManager.selectedConfiguration
        val targets = ExecutionTargetManager.getInstance(project)
        val originalTarget = ExecutionTargetManager.getActiveTarget(project)
        val settings = runManager.createConfiguration("xmake", XMakeRunConfigurationType.getInstance().factory)
        configuration = settings.configuration as XMakeProfileRunConfiguration
        Disposer.register(lifetime) {
            runManager.selectedConfiguration = originalConfiguration
            runManager.removeConfiguration(settings)
            profiles.replaceProfiles(originalProfiles)
            targets.activeTarget = originalTarget
            if (TrustedProjects.isProjectTrusted(project) != wasTrusted) {
                TrustedProjects.setProjectTrusted(project, wasTrusted)
            }
        }
        profiles.replaceProfiles(listOf(first, second))
        runManager.addConfiguration(settings)
        runManager.selectedConfiguration = settings
        targets.activeTarget = DefaultExecutionTarget.INSTANCE

        val scope = CoroutineScope(serviceJob + Dispatchers.Default)
        Disposer.register(lifetime) { serviceJob.cancel() }
        val service = XMakeExecutionTargetSyncService(project, scope)
        Disposer.register(lifetime, service)
        val startup = requireNotNull(service.start())
        PlatformTestUtil.waitWithEventsDispatching("target synchronizer did not finish startup", {
            val target = ExecutionTargetManager.getActiveTarget(project) as? XMakeBuildProfileExecutionTarget
            startup.isCompleted && target?.profileId == first.id
        }, 10)
        assertFalse(startup.isCancelled)
        awaitTargetSync()
        assertEquals(first.id, configuration.preferredBuildProfileId)
        assertTrue("startup must not configure", configureFailures.isEmpty())
    }

    override fun tearDown() {
        try {
            Disposer.dispose(lifetime)
        } finally {
            super.tearDown()
        }
    }

    fun testAnUntrustedProjectRunsNoConfigureForATargetChange() {
        setUntrusted()
        fireTargetChanged(second)
        awaitTargetSync()
        assertEquals(second.id, configuration.preferredBuildProfileId)
        assertTrue(configureFailures.isEmpty())
    }

    fun testTrustRunsTheConfigureTheUntrustedProjectSkipped() {
        setUntrusted()
        fireTargetChanged(second)
        awaitTargetSync()
        assertTrue(configureFailures.isEmpty())

        ExecutionTargetManager.getInstance(project).setActiveTarget(targetOf(second))
        awaitTargetSync()
        assertTrue(configureFailures.isEmpty())

        TrustedProjects.setProjectTrusted(project, true)
        awaitTargetSync()
        assertEquals(listOf("Configure failed for profile 'Two'"), configureFailures.map { it.title })
    }

    fun testATrustedProjectRunsTheConfigureForATargetChange() {
        val info = XMakeInfoManager.getInstance(project)
        val checks = info.refusalsAskedForCount
        ExecutionTargetManager.getInstance(project).setActiveTarget(targetOf(second))
        awaitTargetSync()
        assertEquals(second.id, configuration.preferredBuildProfileId)
        assertTrue("the newly selected installation needs a version check", info.refusalsAskedForCount > checks)
        assertEquals(listOf("Configure failed for profile 'Two'"), configureFailures.map { it.title })

        fireTargetChanged(second)
        awaitTargetSync()
        assertEquals("a repeated target event must not reconfigure", 1, configureFailures.size)
    }

    // The synchronous listener launches work in this service's scope. Neither profile
    // has a toolkit, so any configure must post its failure before the job ends.
    // No build task can outlive the job in this fixture.
    private fun awaitTargetSync() {
        PlatformTestUtil.waitWithEventsDispatching("target synchronization did not finish", {
            serviceJob.children.none()
        }, 10)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
    }

    private fun fireTargetChanged(profile: XMakeBuildProfile) {
        project.messageBus.syncPublisher(ExecutionTargetManager.TOPIC).activeTargetChanged(targetOf(profile))
    }

    private fun targetOf(profile: XMakeBuildProfile): XMakeBuildProfileExecutionTarget =
        XMakeBuildProfileExecutionTarget(project, profile)

    private fun setUntrusted() {
        // Keep checks enabled until teardown disconnects the synchronizer. Otherwise
        // restoring trust could start a configure after the negative assertion.
        TrustedProjectsTestUtil.enableTrustedProjectsCheck(testRootDisposable)
        TrustedProjects.setProjectTrusted(project, false)
        assertFalse(TrustedProjects.isProjectTrusted(project))
    }
}
