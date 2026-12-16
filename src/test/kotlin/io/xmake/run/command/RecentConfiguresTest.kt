package io.xmake.run.command

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.xmake.project.directory.XMakeProjectDirectoryManager
import io.xmake.project.profile.XMakeBuildProfileManager
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** The configure runs the executor answers lately: a recorded one answers its repeat, another
 *  one answers nothing, and a change of the profile, the project directory, the toolkit or a
 *  saved description file ends every recorded answer. */
class RecentConfiguresTest : BasePlatformTestCase() {

    private lateinit var scope: CoroutineScope
    private lateinit var recentConfigures: RecentConfigures

    override fun setUp() {
        super.setUp()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        Disposer.register(testRootDisposable) { scope.cancel() }
        recentConfigures = RecentConfigures(project, scope)
    }

    private fun configure(commandLine: String = "xmake config -y"): XMakeCommand =
        XMakeCommand(
            GeneralCommandLine("xmake").withParameters(commandLine.split(" ").drop(1))
                .withEnvironment(XMAKE_CONFIG_DIRECTORY_ENV, "C:/proj/.idea/xmake/profiles/p/hash"),
            toolkit = Toolkit(name = "xmake", host = ToolkitHost(), path = "C:/xmake/xmake.exe"),
            workingDirectory = "C:/proj",
            configurationDirectory = "C:/proj/.idea/xmake/profiles/p/hash",
            isConfigure = true,
        )

    private fun recordConfigure() {
        recentConfigures.record(configure(), recentConfigures.generation)
    }

    fun testInvalidationDuringConfigureRejectsItsLateSuccess() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val running = launch {
            val command = configure()
            val generation = recentConfigures.generation
            started.complete(Unit)
            finish.await()
            recentConfigures.record(command, generation)
        }
        started.await()
        project.messageBus.syncPublisher(XMakeBuildProfileManager.TOPIC).profilesChanged()
        finish.complete(Unit)
        running.join()
        assertFalse(recentConfigures.justSucceeded(configure()))
        recordConfigure()
        assertTrue(recentConfigures.justSucceeded(configure()))
    }

    fun testAnUnrecordedConfigureAnswersNothing() {
        assertFalse(recentConfigures.justSucceeded(configure()))
    }

    fun testARecordedConfigureAnswersItsRepeatAndNoOther() {
        recordConfigure()

        assertTrue(recentConfigures.justSucceeded(configure()))
        assertFalse(recentConfigures.justSucceeded(configure(commandLine = "xmake config -y -m debug")))
    }

    fun testAProfileChangeEndsTheRecordedAnswer() {
        recordConfigure()
        assertTrue(recentConfigures.justSucceeded(configure()))

        project.messageBus.syncPublisher(XMakeBuildProfileManager.TOPIC).profilesChanged()

        assertFalse(recentConfigures.justSucceeded(configure()))
        recordConfigure()
        assertTrue(recentConfigures.justSucceeded(configure()))
    }

    fun testAProjectDirectoryChangeEndsTheRecordedAnswer() {
        recordConfigure()

        project.messageBus.syncPublisher(XMakeProjectDirectoryManager.TOPIC).projectDirectoryChanged()

        assertFalse(recentConfigures.justSucceeded(configure()))
    }

    fun testAToolkitChangeEndsTheRecordedAnswer() {
        recordConfigure()

        project.messageBus.syncPublisher(ToolkitListener.TOPIC).toolkitsChanged()

        assertFalse(recentConfigures.justSucceeded(configure()))
    }

    fun testASavedDescriptionFileEndsTheRecordedAnswer() {
        val script = myFixture.configureByText("xmake.lua", "set_project(\"demo\")\n").containingFile.virtualFile
        val previousOwner = SupervisorJob()
        val previous = RecentConfigures(project, CoroutineScope(previousOwner))
        runBlocking { previousOwner.cancelAndJoin() }
        val previousGeneration = previous.generation
        recordConfigure()

        WriteCommandAction.runWriteCommandAction(project) {
            VfsUtil.saveText(script, "set_project(\"demo\")\n-- saved\n")
        }

        // The VFS tells its asynchronous listeners once the write action has ended.
        val deadline = System.currentTimeMillis() + 10_000
        while (recentConfigures.justSucceeded(configure()) && System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }
        assertFalse("the saved description file ended nothing", recentConfigures.justSucceeded(configure()))
        assertEquals("a stopped executor still received VFS events", previousGeneration, previous.generation)
    }
}
