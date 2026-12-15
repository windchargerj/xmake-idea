package io.xmake.project.profile.ui

import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType.LOCAL
import io.xmake.project.toolkit.ToolkitManager

/** The build profile form's contract off the screen: what a reset puts in the fields the
 *  editor snapshots, and what the toolkit selection commits. The load of the options itself
 *  is gated on the panel being shown, which a headless test never is. */
class XMakeBuildProfileFormTest : BasePlatformTestCase() {

    private val toolkit = Toolkit(name = "form xmake", host = ToolkitHost(LOCAL), path = "C:/xmake/xmake.exe")

    private lateinit var form: XMakeBuildProfileForm

    override fun setUp() {
        super.setUp()
        val previous = ToolkitManager.getInstance().state
        ToolkitManager.getInstance().loadState(ToolkitManager.State().apply {
            registeredToolkits.add(toolkit)
            defaultToolkitId = toolkit.id
        })
        Disposer.register(testRootDisposable) { ToolkitManager.getInstance().loadState(previous) }
        form = XMakeBuildProfileForm(project)
        Disposer.register(testRootDisposable, form)
    }

    fun testAResetShowsTheProfileInEveryFieldTheSnapshotTakes() {
        val profile = XMakeBuildProfile(
            name = "p",
            toolkitId = toolkit.id,
            platform = "windows",
            architecture = "x64",
            toolchain = "mingw",
            buildMode = "debug",
            buildDirectory = "build/x",
            androidNdkDirectory = "ndk",
            verbose = true,
            configureArguments = "--warn",
        )
        form.reset(profile)

        assertEquals(profile.copy(name = "snapshot"), form.createProfileSnapshot("snapshot"))
    }

    fun testAResetOfAProfileWithoutAToolkitCommitsNoToolkit() {
        form.reset(XMakeBuildProfile(name = "p"))

        assertNull(form.createProfileSnapshot("s").toolkitId)
        assertNull(form.commitToolkitSelection())
    }

    fun testAResetCommitsItsToolkitOnTheSettingsApplyPath() {
        form.reset(XMakeBuildProfile(name = "p", toolkitId = toolkit.id))

        assertEquals(toolkit.id, form.commitToolkitSelection()?.id)
    }
}
