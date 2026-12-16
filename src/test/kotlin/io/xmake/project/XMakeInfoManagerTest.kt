package io.xmake.project

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.command.WriteCommandAction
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
import io.xmake.project.language.XMakeApis
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.profile.xmakeBuildProfiles
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitListener
import io.xmake.project.toolkit.XMakeVersionRefusal
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** What the info manager announces on its topic, by cause, and of a refused xmake version. A
 *  file event reaches the manager on a background thread, so its announcement waits for the
 *  event queue. */
class XMakeInfoManagerTest : BasePlatformTestCase() {

    private val changes = CopyOnWriteArrayList<XMakeInfoChange>()
    private val announcements = CopyOnWriteArrayList<Notification>()

    override fun setUp() {
        super.setUp()
        XMakeInfoManager.getInstance(project)
        project.awaitInitialDirectoryResolution()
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
    }

    // VFS_CHANGES_BG runs inside the write action. By the time the write returns,
    // the manager has queued any resulting announcements on the EDT.
    private fun assertNoAnnouncement(message: String) {
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        assertTrue("$message: $changes", changes.isEmpty())
    }

    private fun assertScriptAnnounced() {
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        assertEquals(listOf(XMakeInfoChange.PROJECT_SCRIPT), changes.distinct())
        changes.clear()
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
        assertNoAnnouncement("nothing is loaded yet, so nothing counts")
        catalog.publishApi(XMakeApis(descriptionFiles = listOf(settings.path)).toTestCatalog())

        save(helper)
        assertNoAnnouncement("a file xmake did not load announced")

        myFixture.addFileToProject("modules/new.lua", "")
        assertNoAnnouncement("a .lua file that appears elsewhere announced")

        save(settings)
        assertScriptAnnounced()

        myFixture.addFileToProject("cfg/new.lua", "")
        assertScriptAnnounced()
    }

    /** A directory counts by the .lua files in it: the announcement of its renaming comes from
     *  the directory's own event, read on the thread the events arrive on. */
    fun testAnnouncesADirectoryThatHoldsALuaFileWhenItIsRenamed() {
        val catalog = FakeXMakeCatalogSource()
        project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, catalog, testRootDisposable)
        val root = myFixture.addFileToProject("xmake.lua", "").virtualFile
        val cfg = myFixture.addFileToProject("cfg/settings.lua", "").virtualFile.parent
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        changes.clear()
        catalog.publishApi(XMakeApis(descriptionFiles = listOf(root.path)).toTestCatalog())

        WriteCommandAction.runWriteCommandAction(project) { cfg.rename(null, "conf") }

        assertScriptAnnounced()
    }

    /** A deleted directory can no longer be read when its event arrives: it is announced by
     *  the file xmake loaded that lay under it. */
    fun testAnnouncesADirectoryThatGoesWhenALoadedFileLayUnderIt() {
        val catalog = FakeXMakeCatalogSource()
        project.registerOrReplaceServiceInstance(XMakeCatalogSource::class.java, catalog, testRootDisposable)
        val root = myFixture.addFileToProject("xmake.lua", "").virtualFile
        val settings = myFixture.addFileToProject("cfg/settings.lua", "").virtualFile
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        changes.clear()
        catalog.publishApi(XMakeApis(descriptionFiles = listOf(root.path, settings.path)).toTestCatalog())

        WriteCommandAction.runWriteCommandAction(project) { settings.parent.delete(null) }

        assertScriptAnnounced()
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

        try {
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
        } finally {
            manager.updateVersionRefusal(toolkit, null)
        }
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
        val unrelated = myFixture.addFileToProject("unrelated.lua", "return 1\n").virtualFile
        assertNoAnnouncement("creating an unrelated file announced a change")
        val script = myFixture.addFileToProject("xmake.lua", "set_project(\"p\")\n").virtualFile
        assertScriptAnnounced()

        save(unrelated)
        assertNoAnnouncement("saving an unrelated file announced a change")

        save(script)
        assertScriptAnnounced()
    }

    /** The refusal ask runs `xmake show -l toolchains`, which loads the project's script: the
     *  open-time ask and the automatic toolkit-detection cascade both stop while the project
     *  is untrusted. */
    fun testAnUntrustedProjectAsksForNoVersionRefusal() {
        project.withInitiallyUntrustedProject {
            val manager = XMakeInfoManager.getInstance(project)
            val asked = manager.refusalsAskedForCount

            manager.learnActiveProfileRefusal()
            project.messageBus.syncPublisher(ToolkitListener.TOPIC).toolkitsChanged()

            // Both entry points decide synchronously whether to enqueue the ask.
            assertEquals(listOf(XMakeInfoChange.TOOLKIT), changes)
            assertEquals(asked, manager.refusalsAskedForCount)
        }
    }

    fun testTrustRunsTheRefusalAskTheUntrustedProjectSkipped() {
        withRefusalProject {
            project.withInitiallyUntrustedProject {
                val manager = XMakeInfoManager.getInstance(project)
                val asked = manager.refusalsAskedForCount

                manager.learnActiveProfileRefusal()
                assertEquals(asked, manager.refusalsAskedForCount)

                TrustedProjects.setProjectTrusted(project, true)
                assertEquals(asked + 1, manager.refusalsAskedForCount)
            }
        }
    }

    fun testABurstOfRefusalAsksRunsOnce() {
        withRefusalProject {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val manager = XMakeInfoManager(project, scope)
            try {
                repeat(3) { manager.learnActiveProfileRefusal() }
                assertEquals(3, manager.refusalsAskedForCount)

                PlatformTestUtil.waitWithEventsDispatching("the refusal burst never ran", {
                    manager.refusalsRunCount > 0
                }, 10)

                // The counter marks a start. Observe two more debounce periods for
                // an unexpected second run, even if the first completed quickly.
                val firstRun = TimeSource.Monotonic.markNow()
                PlatformTestUtil.waitWithEventsDispatching("the refusal burst ran again", {
                    assertEquals(1, manager.refusalsRunCount)
                    firstRun.elapsedNow() >= 700.milliseconds
                }, 10)
            } finally {
                Disposer.dispose(manager)
                scope.cancel()
            }
        }
    }

    /** The directory resolver validates a real script on disk. */
    private fun withRefusalProject(test: () -> Unit) {
        val profiles = project.xmakeBuildProfiles
        val original = profiles.profiles
        val directory = Files.createTempDirectory("xmake-refusal-").toFile()
        try {
            File(directory, "xmake.lua").writeText("set_project(\"p\")\n")
            profiles.replaceProfiles(listOf(XMakeBuildProfile.createDefault(project)))
            project.withTemporaryXMakeDirectory(directory, test)
        } finally {
            profiles.replaceProfiles(original)
            directory.deleteRecursively()
        }
    }
}
