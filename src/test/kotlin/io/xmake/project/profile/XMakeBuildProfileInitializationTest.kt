package io.xmake.project.profile

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.extensions.ExtensionPointName
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.ExtensionTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.project.toolkit.ToolkitManager
import io.xmake.utils.extension.SshToolkitHostExtensionImpl
import io.xmake.utils.extension.ToolkitHostExtension
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.jdom.Element

class XMakeBuildProfileInitializationTest : BasePlatformTestCase() {
    private val local = Toolkit(path = "/local/xmake")
    private val ssh = Toolkit(host = ToolkitHost(ToolkitHostType.SSH, "dev@example.test:22"), path = "/bin/xmake")
    private lateinit var toolkits: ToolkitManager
    private var sshReads = 0

    override fun setUp() {
        super.setUp()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        Disposer.register(testRootDisposable) { scope.cancel() }
        toolkits = ToolkitManager(scope)
        ApplicationManager.getApplication().registerOrReplaceServiceInstance(
            ToolkitManager::class.java, toolkits, testRootDisposable
        )
        // Project startup can run an independent detection in the background. Count only
        // synchronous calls from the operations under test, which run on the EDT.
        val caller = Thread.currentThread()
        val hosts = object : ToolkitHostExtension by SshToolkitHostExtensionImpl() {
            override fun getHosts(project: Project?): List<ToolkitHost> {
                if (Thread.currentThread() === caller) sshReads++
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

    fun testLoadingALegacyWslPathKeepsItUntilTheDistributionIsKnown() {
        val wsl = Toolkit(host = ToolkitHost(ToolkitHostType.WSL, "missing-test-distribution"), path = "/bin/xmake")
        register(wsl)
        val profile = XMakeBuildProfile(toolkitId = wsl.id)
        val state = Element("XMakeBuildProfiles")
        XMakeBuildProfileXml.writeProfiles(state, listOf(profile))
        val pending = mapOf(profile.id to XMakeBuildProfileXml.PendingLegacyDirectory(wsl.id, "/home/dev/project"))
        XMakeBuildProfileXml.writeLegacyWorkingDirectories(state, pending)

        val profiles = XMakeBuildProfileManager(project)
        profiles.loadState(state)
        assertEquals(pending, XMakeBuildProfileXml.readLegacyWorkingDirectories(profiles.state))
        assertEquals(0, sshReads)
    }

    private fun register(vararg installations: Toolkit) {
        toolkits.loadState(ToolkitManager.State().apply {
            registeredToolkits.addAll(installations)
            defaultToolkitId = installations.last().id
        })
    }

    private fun assertInitialSelection(expectedId: String?) {
        val profiles = XMakeBuildProfileManager(project)
        profiles.noStateLoaded()
        assertEquals(expectedId, profiles.profiles.single().toolkitId)
        profiles.loadState(Element("XMakeBuildProfiles"))
        assertEquals(expectedId, profiles.profiles.single().toolkitId)
    }
}
