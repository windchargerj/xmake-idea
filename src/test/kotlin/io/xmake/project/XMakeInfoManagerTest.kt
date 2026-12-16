package io.xmake.project

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.catalog.toTestCatalog
import io.xmake.project.directory.XMakeProjectDirectoryManager
import io.xmake.project.directory.XMakeProjectDirectoryResolutionService
import io.xmake.project.directory.XMakeProjectDirectoryState
import io.xmake.project.directory.hasXMakeProjectDirectorySource
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.language.XMakeApis
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.profile.XMakeBuildProfileManager
import io.xmake.project.profile.xmakeBuildProfiles
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitListener
import io.xmake.project.toolkit.XMakeVersionRefusal
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

/** What the info manager announces on its topic, by cause, and of a refused xmake version. A
 *  file event reaches the manager on a background thread, so its announcement waits for the
 *  event queue. */
class XMakeInfoManagerTest : BasePlatformTestCase() {

    private val changes = CopyOnWriteArrayList<XMakeInfoChange>()
    private val announcements = CopyOnWriteArrayList<Notification>()

    override fun setUp() {
        super.setUp()
        project.messageBus.connect(testRootDisposable).subscribe(
            XMakeInfoManager.TOPIC,
            XMakeInfoManager.Listener { changes += it },
        )
        project.messageBus.connect(testRootDisposable).subscribe(
            Notifications.TOPIC,
            object : Notifications {
                override fun notify(notification: Notification) {
                    announcements += notification
                }
            },
        )
        XMakeInfoManager.getInstance(project)
        // The framework keeps the project between the tests of this class, and the directory
        // resolution announces its first answer whenever a test first needs it: let that
        // arrive before the test counts.
        runBlocking { project.service<XMakeProjectDirectoryResolutionService>().awaitInitialResolution() }
        awaitQuiet()
        changes.clear()
    }

    override fun tearDown() {
        try {
            // The framework keeps the project between the tests of this class: a profile a
            // test wrote, and its trust answer, would answer the next test.
            project.xmakeBuildProfiles.replaceProfiles(listOf(XMakeBuildProfile.createDefault(project)))
            TrustedProjects.setProjectTrusted(project, true)
        } finally {
            super.tearDown()
        }
    }

    /** Waits for an announcement and takes it; null when none came in time. */
    private fun awaitAnnouncement(): XMakeInfoChange? {
        val deadline = System.currentTimeMillis() + 10_000
        while (changes.isEmpty() && System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }
        return changes.firstOrNull().also { changes.remove(it) }
    }

    /** Whether no announcement came in [ms]. */
    private fun quiet(ms: Long): Boolean {
        val before = changes.size
        val deadline = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }
        return changes.size == before
    }

    /** Lets the announcements on their way arrive, each in a batch of its own. */
    private fun awaitQuiet() {
        while (!quiet(400)) {
            // more came
        }
    }

    private fun save(file: VirtualFile) {
        val text = file.inputStream.readBytes().toString(Charsets.UTF_8)
        WriteCommandAction.runWriteCommandAction(project) { VfsUtil.saveText(file, "$text-- saved again\n") }
    }

    /** The files xmake said it loaded come from the catalog: one of them is announced when
     *  saved, whatever its name. A .lua file xmake did not load is announced when it appears
     *  where the loaded files are, and is not announced when it is saved or appears elsewhere. */
    fun testAnnouncesASavedFileXmakeLoadedAndNoOther() {
        val catalog = FakeXMakeCatalogSource()
        project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, catalog, testRootDisposable)
        val settings = myFixture.addFileToProject("cfg/settings.lua", "set_project(\"p\")\n").virtualFile
        val helper = myFixture.addFileToProject("modules/helper.lua", "return 1\n").virtualFile
        assertTrue("nothing is loaded yet, so nothing counts", quiet(700))
        catalog.publishApi(XMakeApis(descriptionFiles = listOf(settings.path)).toTestCatalog())

        save(helper)
        assertTrue("a file xmake did not load announced", quiet(700))

        myFixture.addFileToProject("modules/new.lua", "")
        assertTrue("a .lua file that appears elsewhere announced", quiet(700))

        save(settings)
        assertEquals(XMakeInfoChange.PROJECT_SCRIPT, awaitAnnouncement())
        awaitQuiet()

        myFixture.addFileToProject("cfg/new.lua", "")
        assertEquals("a .lua file that appears where the loaded files are", XMakeInfoChange.PROJECT_SCRIPT, awaitAnnouncement())
    }

    /** A directory counts by the .lua files in it: the announcement of its renaming comes from
     *  the directory's own event, read on the thread the events arrive on. */
    fun testAnnouncesADirectoryThatHoldsALuaFileWhenItIsRenamed() {
        val catalog = FakeXMakeCatalogSource()
        project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, catalog, testRootDisposable)
        val root = myFixture.addFileToProject("xmake.lua", "").virtualFile
        val cfg = myFixture.addFileToProject("cfg/settings.lua", "").virtualFile.parent
        awaitQuiet()
        changes.clear()
        catalog.publishApi(XMakeApis(descriptionFiles = listOf(root.path)).toTestCatalog())

        WriteCommandAction.runWriteCommandAction(project) { cfg.rename(null, "conf") }

        assertEquals(XMakeInfoChange.PROJECT_SCRIPT, awaitAnnouncement())
    }

    /** A deleted directory can no longer be read when its event arrives: it is announced by
     *  the file xmake loaded that lay under it. */
    fun testAnnouncesADirectoryThatGoesWhenALoadedFileLayUnderIt() {
        val catalog = FakeXMakeCatalogSource()
        project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, catalog, testRootDisposable)
        val root = myFixture.addFileToProject("xmake.lua", "").virtualFile
        val settings = myFixture.addFileToProject("cfg/settings.lua", "").virtualFile
        awaitQuiet()
        changes.clear()
        catalog.publishApi(XMakeApis(descriptionFiles = listOf(root.path, settings.path)).toTestCatalog())

        WriteCommandAction.runWriteCommandAction(project) { settings.parent.delete(null) }

        assertEquals(XMakeInfoChange.PROJECT_SCRIPT, awaitAnnouncement())
    }

    /** The balloons about a refused xmake version: the manager may share the topic with others. */
    private fun refusalAnnouncements(): List<Notification> =
        announcements.filter { it.title == "The project needs a newer xmake" }

    /** The refusal answers for one installation, and is announced once until an answer clears
     *  it: whichever path learns it first raises the balloon, a later one only records. The
     *  balloon carries what xmake said. */
    fun testARefusalIsRecordedPerInstallationAndAnnouncedOnce() {
        val manager = XMakeInfoManager.getInstance(project)
        val toolkit = Toolkit(name = "xmake", path = "C:/xmake/xmake.exe")
        val other = Toolkit(name = "other xmake", path = "D:/xmake/xmake.exe")
        val refusal = XMakeVersionRefusal(toolkit, "9.9.9")

        manager.updateVersionRefusal(toolkit, refusal)
        manager.updateVersionRefusal(toolkit, refusal)

        assertEquals(refusal, manager.versionRefusal(toolkit))
        assertNull(manager.versionRefusal(other))
        assertEquals(1, refusalAnnouncements().size)
        assertTrue(refusalAnnouncements().single().content.contains("xmake 9.9.9 or newer"))

        // A project that no longer refuses clears it, and the next refusal is announced again.
        manager.updateVersionRefusal(toolkit, null)
        assertNull(manager.versionRefusal(toolkit))

        manager.updateVersionRefusal(toolkit, refusal)
        assertEquals(2, refusalAnnouncements().size)
    }

    fun testSwitchingBackToARefusedInstallationDoesNotRepeatItsNotification() {
        val manager = XMakeInfoManager.getInstance(project)
        val first = Toolkit(name = "first", path = "C:/first/xmake.exe")
        val second = Toolkit(name = "second", path = "C:/second/xmake.exe")
        try {
            manager.updateVersionRefusal(first, XMakeVersionRefusal(first, "3.0"))
            manager.updateVersionRefusal(second, XMakeVersionRefusal(second, "3.0"))
            manager.updateVersionRefusal(first, XMakeVersionRefusal(first, "3.1"))
            assertEquals("3.1", manager.versionRefusal(first)?.minimumVersion)
            assertEquals(2, refusalAnnouncements().size)
        } finally {
            manager.updateVersionRefusal(first, null)
            manager.updateVersionRefusal(second, null)
        }
    }

    fun testAnnouncesAToolkitChangeAsSuch() {
        project.messageBus.syncPublisher(ToolkitListener.TOPIC).toolkitsChanged()

        assertEquals(listOf(XMakeInfoChange.TOOLKIT), changes)
    }

    fun testAnnouncesAProjectDirectoryChangeAsSuch() {
        project.messageBus.syncPublisher(XMakeProjectDirectoryManager.TOPIC).projectDirectoryChanged()
        project.messageBus.syncPublisher(XMakeProjectDirectoryResolutionService.TOPIC).projectDirectoryResolutionUpdated()

        assertEquals(listOf(XMakeInfoChange.PROJECT_DIRECTORY, XMakeInfoChange.PROJECT_DIRECTORY), changes)
    }

    fun testAnnouncesASavedXmakeLuaAsSuch() {
        myFixture.addFileToProject("xmake.lua", "")
        val deadline = System.currentTimeMillis() + 10_000
        while (changes.isEmpty() && System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }

        assertEquals(XMakeInfoChange.PROJECT_SCRIPT, changes.distinct().single())
    }

    /** The refusal ask runs `xmake show -l toolchains`, which loads the project's script: the
     *  open-time ask and the automatic toolkit-detection cascade both stop while the project
     *  is untrusted. */
    fun testAnUntrustedProjectAsksForNoVersionRefusal() {
        val property = TrustedProjects.TRUST_HEADLESS_DISABLED_PROPERTY
        val previous = System.setProperty(property, "false")
        try {
            TrustedProjects.setProjectTrusted(project, false)
            val manager = XMakeInfoManager.getInstance(project)
            val asked = manager.refusalsAskedForCount

            manager.learnActiveProfileRefusal()
            project.messageBus.syncPublisher(ToolkitListener.TOPIC).toolkitsChanged()
            awaitQuiet()

            assertEquals(asked, manager.refusalsAskedForCount)
        } finally {
            if (previous == null) System.clearProperty(property) else System.setProperty(property, previous)
            TrustedProjects.setProjectTrusted(project, true)
        }
    }

    /** A project trusted after the ask was stopped runs it once, for the profile it asks
     *  about and through the cached directory answer. The directory is a real one: the
     *  fixture's own files never reach the disk the resolution validates against. */
    fun testTrustRunsTheRefusalAskTheUntrustedProjectSkipped() {
        val property = TrustedProjects.TRUST_HEADLESS_DISABLED_PROPERTY
        val previous = System.setProperty(property, "false")
        val directory = Files.createTempDirectory("xmake-trusted-").toFile()
        try {
            File(directory, "xmake.lua").writeText("set_project(\"p\")\n")
            project.xmakeBuildProfiles.replaceProfiles(listOf(XMakeBuildProfile.createDefault(project)))
            project.xmakeProjectDirectories.replaceState(
                XMakeProjectDirectoryState(localDirectory = directory.path),
            )
            // The cached directory answer follows the state on the next resolution pass; the
            // resolution service's async VFS listener does not fire in tests, so the change
            // is announced the way a configured directory announces itself.
            project.messageBus.syncPublisher(XMakeProjectDirectoryManager.TOPIC).projectDirectoryChanged()
            val directoryDeadline = System.currentTimeMillis() + 10_000
            while (!project.hasXMakeProjectDirectorySource && System.currentTimeMillis() < directoryDeadline) {
                PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
                Thread.sleep(20)
            }
            TrustedProjects.setProjectTrusted(project, false)
            val manager = XMakeInfoManager.getInstance(project)
            val asked = manager.refusalsAskedForCount

            manager.learnActiveProfileRefusal()
            assertEquals(asked, manager.refusalsAskedForCount)

            TrustedProjects.setProjectTrusted(project, true)
            assertEquals(asked + 1, manager.refusalsAskedForCount)
        } finally {
            if (previous == null) System.clearProperty(property) else System.setProperty(property, previous)
            TrustedProjects.setProjectTrusted(project, true)
            project.xmakeProjectDirectories.replaceState(XMakeProjectDirectoryState())
            directory.deleteRecursively()
        }
    }

    /** A burst of refusal asks runs once: the asks collapse in the lane, whatever the ask
     *  itself would answer. The manager here is a fresh instance, so the counters of the
     *  project's own one answer no test. */
    fun testABurstOfRefusalAsksRunsOnce() {
        val directory = Files.createTempDirectory("xmake-refusal-burst-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            File(directory, "xmake.lua").writeText("set_project(\"p\")\n")
            project.xmakeBuildProfiles.replaceProfiles(listOf(XMakeBuildProfile.createDefault(project)))
            project.xmakeProjectDirectories.replaceState(
                XMakeProjectDirectoryState(localDirectory = directory.path),
            )
            project.messageBus.syncPublisher(XMakeProjectDirectoryManager.TOPIC).projectDirectoryChanged()
            val directoryDeadline = System.currentTimeMillis() + 10_000
            while (!project.hasXMakeProjectDirectorySource && System.currentTimeMillis() < directoryDeadline) {
                PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
                Thread.sleep(20)
            }
            awaitAnnouncementsSettled()

            val manager = XMakeInfoManager(project, scope)
            Disposer.register(testRootDisposable) {
                scope.cancel()
                manager.dispose()
            }

            manager.learnActiveProfileRefusal()
            manager.learnActiveProfileRefusal()
            manager.learnActiveProfileRefusal()
            assertEquals(3, manager.refusalsAskedForCount)

            val deadline = System.currentTimeMillis() + 10_000
            while (manager.refusalsRunCount == 0 && System.currentTimeMillis() < deadline) {
                PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
                Thread.sleep(20)
            }
            assertTrue("the burst never ran", manager.refusalsRunCount >= 1)
            // Past the debounce, nothing of the burst runs again.
            Thread.sleep(700)
            assertEquals(1, manager.refusalsRunCount)
        } finally {
            project.xmakeProjectDirectories.replaceState(XMakeProjectDirectoryState())
            directory.deleteRecursively()
        }
    }

    /** Waits until none of the announcements the info manager hears arrived for a while: a
     *  toolkit detection that answers late announces one of its own, and the burst test counts
     *  the announcements it makes itself. */
    private fun awaitAnnouncementsSettled() {
        var lastAnnounced = System.currentTimeMillis()
        val connection = project.messageBus.connect(testRootDisposable)
        connection.subscribe(ToolkitListener.TOPIC, ToolkitListener { lastAnnounced = System.currentTimeMillis() })
        connection.subscribe(
            XMakeProjectDirectoryManager.TOPIC,
            XMakeProjectDirectoryManager.Listener { lastAnnounced = System.currentTimeMillis() },
        )
        connection.subscribe(
            XMakeProjectDirectoryResolutionService.TOPIC,
            XMakeProjectDirectoryResolutionService.Listener { lastAnnounced = System.currentTimeMillis() },
        )
        connection.subscribe(
            XMakeBuildProfileManager.TOPIC,
            XMakeBuildProfileManager.Listener { lastAnnounced = System.currentTimeMillis() },
        )
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() - lastAnnounced < 1_500 && System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(50)
        }
    }
}
