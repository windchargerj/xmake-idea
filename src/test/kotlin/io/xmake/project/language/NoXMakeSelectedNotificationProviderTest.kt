package io.xmake.project.language

import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.registerOrReplaceServiceInstance
import com.intellij.ui.EditorNotificationPanel
import com.intellij.ui.EditorNotificationProvider
import com.intellij.ui.EditorNotifications
import com.intellij.ui.EditorNotificationsImpl
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.project.directory.XMakeProjectDirectoryState
import io.xmake.project.directory.hasXMakeProjectDirectorySource
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.profile.xmakeBuildProfiles
import java.io.File
import java.nio.file.Files

/** The banner an xmake.lua carries while no build profile selects an xmake. The test framework
 *  keeps the project, and with it the catalog service, between the tests of a class: a test
 *  lets the refresh xmake was asked for end before it records the outcomes it needs. */
class NoXMakeSelectedNotificationProviderTest : BasePlatformTestCase() {

    private val provider: EditorNotificationProvider = NoXMakeSelectedNotificationProvider()

    private val service: XMakeRuntimeCatalogService
        get() = project.service<XMakeCatalogSource>() as XMakeRuntimeCatalogService

    override fun setUp() {
        super.setUp()
        // The editor of the light fixture is no file editor; the banner needs one to sit in.
        myFixture.configureByText("xmake.lua", "set_project(\"p\")\n")
        myFixture.openFileInEditor(myFixture.file.virtualFile)
        settle()
        answer()
    }

    /** Drain startup and profile changes before recording a test outcome. Catalog reads are passive. */
    private fun settle() {
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        await("the refresh") { !service.refreshPending }
    }

    /** A refresh that ended well: no banner. */
    private fun answer() {
        service.recordApiSuccess(service.nextApiGeneration(), XMakeApis())
    }

    private fun selectNoXmake() {
        service.recordApiFailure(service.nextApiGeneration(), XMakeCatalogRefreshFailureKind.NO_TOOLKIT_SELECTED)
    }

    /** The banner the provider gives to the open file editor; null when it gives none. */
    private fun bannerOf(): EditorNotificationPanel? {
        val editor = requireNotNull(FileEditorManager.getInstance(project).getSelectedEditor(myFixture.file.virtualFile))
        return provider.collectNotificationData(project, myFixture.file.virtualFile)?.apply(editor) as? EditorNotificationPanel
    }

    private fun await(what: String, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition() && System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }
        return condition().also { assertTrue("timed out waiting for $what", it) }
    }

    /** The banner the platform attached to the open file editor, once its asynchronous work
     *  is done. */
    private fun bannerInEditor(): EditorNotificationPanel? {
        val notifications = EditorNotifications.getInstance(project) as EditorNotificationsImpl
        notifications.completeAsyncTasks()
        val editor = FileEditorManager.getInstance(project).getSelectedEditor(myFixture.file.virtualFile) ?: return null
        return notifications.getNotificationPanels(editor)[provider.javaClass] as? EditorNotificationPanel
    }

    fun testAReadOnlyCatalogDoesNotProvideABanner() {
        assertSame(service, project.xmakeCatalogRefreshControl)
        selectNoXmake()
        assertNotNull(bannerOf())

        project.registerOrReplaceServiceInstance(
            XMakeCatalogSource::class.java,
            FakeXMakeCatalogSource(),
            testRootDisposable,
        )
        assertNull(project.xmakeCatalogRefreshControl)
        assertNull(bannerOf())
    }

    fun testAnXmakeLuaIsToldWhyItGetsNoApiKnowledge() {
        assertNull("no banner after a refresh that ended well", bannerOf())

        selectNoXmake()
        val banner = requireNotNull(bannerOf()) { "no banner" }
        assertEquals(NoXMakeSelectedNotificationProvider.MESSAGE, banner.text)

        // Any other outcome of a refresh takes the banner away.
        answer()
        assertNull(bannerOf())
        service.recordApiFailure(service.nextApiGeneration(), XMakeCatalogRefreshFailureKind.NON_ZERO_EXIT)
        assertNull(bannerOf())
    }

    /** The link is the action the toolbar already carries: the profiles once the project has a
     *  directory, the directory before that. */
    fun testTheBannerLinksToWhatTheProjectStillNeeds() {
        val profiles = project.xmakeBuildProfiles
        val originalProfiles = profiles.profiles
        val originalDirectory = project.xmakeProjectDirectories.state
        val directory = Files.createTempDirectory("xmake-banner-").toFile()
        try {
            profiles.replaceProfiles(listOf(XMakeBuildProfile(id = "banner")))
            service.requestRefresh()
            settle()
            assertNotNull(requireNotNull(bannerOf()).findLabelByName("Configure XMake Project..."))

            File(directory, "xmake.lua").writeText("set_project(\"p\")\n")
            project.xmakeProjectDirectories.replaceState(XMakeProjectDirectoryState(localDirectory = directory.path))
            assertTrue(await("a project directory") { project.hasXMakeProjectDirectorySource })
            settle()
            assertNotNull(requireNotNull(bannerOf()).findLabelByName("Edit XMake Profiles..."))

            project.xmakeProjectDirectories.replaceState(originalDirectory)
            assertTrue(await("no project directory") { !project.hasXMakeProjectDirectorySource })
            settle()
            assertNotNull(requireNotNull(bannerOf()).findLabelByName("Configure XMake Project..."))
        } finally {
            project.xmakeProjectDirectories.replaceState(originalDirectory)
            profiles.replaceProfiles(originalProfiles)
            directory.deleteRecursively()
            settle()
        }
    }

    fun testOnlyAnXmakeLuaCarriesTheBanner() {
        selectNoXmake()

        myFixture.configureByText("helper.lua", "return 1\n")
        assertNull(provider.collectNotificationData(project, myFixture.file.virtualFile))

        myFixture.configureByText("xmake.lua", "set_project(\"p\")\n")
        assertNotNull(provider.collectNotificationData(project, myFixture.file.virtualFile))
    }

    /** The banner reaches the open editor by itself: the service tells the editors when the
     *  reason begins and when it ends. */
    fun testTheBannerFollowsTheAnswerOfTheRefresh() {
        assertNull(bannerInEditor())

        selectNoXmake()
        await("the banner") { bannerInEditor() != null }

        answer()
        await("the banner to leave") { bannerInEditor() == null }
    }
}
