package io.xmake.project.profile

import com.intellij.execution.wsl.WSLDistribution
import com.intellij.execution.wsl.WslDistributionManager
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.extensions.ExtensionPointName
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.ExtensionTestUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.project.ManualXMakeStartup
import io.xmake.project.directory.XMakeProjectDirectoryManager
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.project.toolkit.ToolkitManager
import io.xmake.utils.extension.SshToolkitHostExtensionImpl
import io.xmake.utils.extension.ToolkitHostExtension
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.jdom.Element

class XMakeBuildProfileInitializationTest : BasePlatformTestCase() {
    private val local = Toolkit(path = "/local/xmake")
    private val ssh = Toolkit(host = ToolkitHost(ToolkitHostType.SSH, "dev@example.test:22"), path = "/bin/xmake")
    private lateinit var toolkits: ToolkitManager
    private lateinit var scope: CoroutineScope
    private var sshReads = 0

    override fun getProjectDescriptor(): LightProjectDescriptor = ManualXMakeStartup

    override fun setUp() {
        super.setUp()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        Disposer.register(testRootDisposable) { scope.cancel() }
        toolkits = ToolkitManager(scope)
        ApplicationManager.getApplication().registerOrReplaceServiceInstance(
            ToolkitManager::class.java, toolkits, testRootDisposable
        )
        project.registerOrReplaceServiceInstance(
            XMakeProjectDirectoryManager::class.java, XMakeProjectDirectoryManager(project), testRootDisposable,
        )
        val hosts = object : ToolkitHostExtension by SshToolkitHostExtensionImpl() {
            override fun getHosts(project: Project?): List<ToolkitHost> {
                sshReads++
                return emptyList()
            }
        }
        ExtensionTestUtil.maskExtensions(
            ExtensionPointName.create<ToolkitHostExtension>("io.xmake.toolkitHostExtension"),
            listOf(hosts), testRootDisposable,
        )
    }

    fun testNoRegistrationsLeaveTheInitialProfileUnbound() {
        assertTrue(toolkits.toolkits(project).isEmpty())
        assertTrue(toolkits.registeredToolkits(project).isEmpty())
        assertNull(toolkits.registeredToolkit("missing", project))
        assertNull(toolkits.defaultRegisteredToolkit(project))
        assertInitialSelection(null)
        assertEquals(0, sshReads)
    }

    fun testLocalRegistrationNeedsNoRemoteHosts() {
        register(local)
        assertEquals(local.id, toolkits.toolkits(project).single().id)
        assertEquals(local.id, toolkits.registeredToolkits(project).single().id)
        assertEquals(local.id, toolkits.defaultRegisteredToolkit(project)?.id)
        assertEquals(local.id, toolkits.defaultRunnableToolkit(project).id)
        assertEquals(local.id, toolkits.register(local.id, project)?.id)
        assertNull(toolkits.register("unknown", project))
        assertInitialSelection(local.id)
        assertEquals(0, sshReads)
    }

    fun testRemoteDefaultIsPreservedOnLoadAndCheckedWhenUsed() {
        register(local, ssh)
        assertInitialSelection(ssh.id)
        assertNull(toolkits.registeredToolkit("missing", project))
        assertEquals(local.id, toolkits.registeredToolkit(local.id, project)?.id)
        assertEquals(local.id, toolkits.defaultRunnableToolkit(project).id)
        assertEquals(0, sshReads)

        val profile = XMakeBuildProfile(toolkitId = ssh.id)
        assertFalse(requireNotNull(profile.resolveToolkit(project)).isAvailable)
        assertEquals(1, sshReads)
        assertEquals(local.id, toolkits.defaultRegisteredToolkit(project)?.id)
        assertEquals(2, sshReads)

        val all = toolkits.toolkits(project)
        assertEquals(listOf(local.id, ssh.id), all.map { it.id })
        assertFalse(all.last().isAvailable)
        assertEquals(3, sshReads)
    }

    fun testUnavailableRegistrationsFallBackToTheFirstRegistration() {
        val other = Toolkit(host = ToolkitHost(ToolkitHostType.SSH, "other@example.test:22"), path = ssh.path)
        register(ssh, other)
        assertEquals(ssh.id, toolkits.defaultRegisteredToolkit(project)?.id)
        assertEquals(1, sshReads)
    }

    fun testAnUnknownDefaultFallsBackToTheFirstRegistrationWithoutDiscovery() {
        toolkits.loadState(ToolkitManager.State().apply {
            registeredToolkits.addAll(listOf(local, ssh))
            defaultToolkitId = "removed"
        })
        assertInitialSelection(local.id)
        assertEquals(0, sshReads)
    }

    fun testMissingRegistrationKeepsItsHostPathAcrossSaveUntilRegistrationAppears() {
        val profile = XMakeBuildProfile(toolkitId = ssh.id)
        val profiles = XMakeBuildProfileManager(project, scope)
        profiles.loadState(legacyState(profile, "/home/dev/app"))
        profiles.handleToolkitChanges()
        profiles.loadState(profiles.state)
        assertEquals(ssh.id, profiles.profiles.single().toolkitId)
        assertTrue(project.xmakeProjectDirectories.state.localDirectory.isEmpty())

        register(ssh)
        profiles.handleToolkitChanges()
        val directory = project.xmakeProjectDirectories.state.hostDirectories.single()
        assertEquals("SSH:dev@example.test:22", directory.hostId)
        assertEquals("/home/dev/app", directory.directory)
        assertTrue(XMakeBuildProfileXml.readLegacyWorkingDirectories(profiles.state).isEmpty())
        assertEquals(0, sshReads)
    }

    fun testChangingToolkitDoesNotTransferAnUnresolvedHostPathToLocal() {
        val profile = XMakeBuildProfile(toolkitId = ssh.id)
        val profiles = XMakeBuildProfileManager(project, scope)
        profiles.loadState(legacyState(profile, "/home/dev/app"))
        profiles.replaceProfiles(listOf(profile.copy(toolkitId = local.id)))
        register(local, ssh)
        profiles.loadState(profiles.state)
        profiles.handleToolkitChanges()
        assertTrue(project.xmakeProjectDirectories.state.localDirectory.isEmpty())
        assertTrue(project.xmakeProjectDirectories.state.hostDirectories.isEmpty())
        assertEquals(0, sshReads)
    }

    fun testOnlyTheCurrentWslPathIsAppliedWhenProfilesReloadDuringMapping() {
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val distribution = object : WSLDistribution("TestUbuntu") {
            override fun getWindowsPath(wslPath: String): String {
                check(!ApplicationManager.getApplication().isDispatchThread)
                if (wslPath == "/mnt/c/old") {
                    started.countDown()
                    check(resume.await(10, TimeUnit.SECONDS))
                }
                return "C:/" + wslPath.substringAfterLast('/')
            }
        }
        installDistributions { listOf(distribution) }
        val wsl = Toolkit(host = ToolkitHost.wsl(distribution), path = "/bin/xmake")
        register(wsl)
        val profile = XMakeBuildProfile(toolkitId = wsl.id)
        val profiles = XMakeBuildProfileManager(project, scope)
        try {
            profiles.loadState(legacyState(profile, "/mnt/c/old"))
            assertTrue("WSL path was never translated", started.await(10, TimeUnit.SECONDS))
            assertEquals("/mnt/c/old", XMakeBuildProfileXml.readLegacyWorkingDirectories(profiles.state)[profile.id]?.directory)
            profiles.loadState(legacyState(profile, "/mnt/c/current"))
        } finally {
            resume.countDown()
        }
        PlatformTestUtil.waitWithEventsDispatching("WSL migration did not finish", {
            project.xmakeProjectDirectories.state.localDirectory.isNotEmpty() &&
                    XMakeBuildProfileXml.readLegacyWorkingDirectories(profiles.state).isEmpty()
        }, 10)
        assertEquals("C:/current", project.xmakeProjectDirectories.state.localDirectory)
        assertEquals(0, sshReads)
    }

    fun testToolkitChangeRetriesALegacyWslPathWhenTheDistributionBecomesKnown() {
        val distribution = object : WSLDistribution("TestUbuntu") {
            override fun getWindowsPath(wslPath: String): String = "C:/project"
        }
        val firstRead = CountDownLatch(1)
        val available = AtomicReference<List<WSLDistribution>>(emptyList())
        installDistributions { available.get().also { firstRead.countDown() } }
        val wsl = Toolkit(host = ToolkitHost.wsl(distribution), path = "/bin/xmake")
        register(wsl)
        val profile = XMakeBuildProfile(toolkitId = wsl.id)
        val profiles = XMakeBuildProfileManager(project, scope)
        profiles.loadState(legacyState(profile, "/home/dev/project"))
        assertTrue(firstRead.await(10, TimeUnit.SECONDS))
        val entry = XMakeBuildProfileXml.readLegacyWorkingDirectories(profiles.state)[profile.id]
        assertEquals(XMakeBuildProfileXml.PendingLegacyDirectory(wsl.id, "/home/dev/project"), entry)
        available.set(listOf(distribution))
        profiles.handleToolkitChanges()
        PlatformTestUtil.waitWithEventsDispatching("the deferred path was never applied", {
            project.xmakeProjectDirectories.state.localDirectory == "C:/project" &&
                    XMakeBuildProfileXml.readLegacyWorkingDirectories(profiles.state).isEmpty()
        }, 10)
        assertEquals(0, sshReads)
    }

    private fun installDistributions(distributions: () -> List<WSLDistribution>) {
        val manager = object : WslDistributionManager() {
            override fun getLastInstalledDistributions() = distributions()
            override fun getInstalledDistributions(): List<WSLDistribution> = error("Unexpected WSL discovery")
            override fun loadInstalledDistributionMsIds(): List<String> = error("Unexpected WSL discovery")
            override fun loadInstalledDistributionsWithVersions(): Nothing = error("Unexpected WSL discovery")
        }
        ApplicationManager.getApplication().registerOrReplaceServiceInstance(
            WslDistributionManager::class.java, manager, testRootDisposable,
        )
    }

    private fun legacyState(profile: XMakeBuildProfile, directory: String): Element {
        val state = Element("XMakeBuildProfiles")
        XMakeBuildProfileXml.writeProfiles(state, listOf(profile))
        val pending = mapOf(profile.id to XMakeBuildProfileXml.PendingLegacyDirectory(profile.toolkitId, directory))
        XMakeBuildProfileXml.writeLegacyWorkingDirectories(state, pending)
        return state
    }

    private fun register(vararg installations: Toolkit) {
        toolkits.loadState(ToolkitManager.State().apply {
            registeredToolkits.addAll(installations)
            defaultToolkitId = installations.last().id
        })
    }

    private fun assertInitialSelection(expectedId: String?) {
        val profiles = XMakeBuildProfileManager(project, scope)
        profiles.noStateLoaded()
        assertEquals(expectedId, profiles.profiles.single().toolkitId)
        profiles.loadState(Element("XMakeBuildProfiles"))
        assertEquals(expectedId, profiles.profiles.single().toolkitId)
    }
}
