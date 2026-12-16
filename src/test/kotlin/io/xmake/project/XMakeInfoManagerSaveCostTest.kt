package io.xmake.project

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.project.language.XMakeRuntimeCatalogService
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.profile.xmakeBuildProfiles
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType.LOCAL
import io.xmake.run.command.XMakeCompileCommandsSynchronizer
import io.xmake.run.command.xmakeExecutor
import java.io.File
import java.nio.file.Files
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** Count real process starts for one save with the default refresh settings.
 *  The executable records requests. The individual services test how answers are handled. */
class XMakeInfoManagerSaveCostTest : BasePlatformTestCase() {

    private lateinit var directory: File
    private lateinit var invocationLog: File

    // A host scan finishing during the save would independently refresh compile_commands.
    override fun getProjectDescriptor(): LightProjectDescriptor = ManualXMakeStartup

    override fun setUp() {
        super.setUp()
        // The save's VFS event must reach the project-scoped listeners, so the fake project
        // lives under the fixture's root, where the events are delivered.
        val root = File(requireNotNull(project.basePath)).apply { mkdirs() }
        directory = Files.createTempDirectory(root.toPath(), "xmake-save-cost-").toFile()
        invocationLog = File(directory, "invocations.log")
    }

    override fun tearDown() {
        try {
            directory.deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    /** The executable every xmake command of this test runs instead: it logs its arguments
     *  and answers nothing, so every consumer of the answer fails on its own, off the count. */
    private fun fakeXmakeLog(): String {
        val logPath = invocationLog.path.replace('\\', '/')
        val windowsFake = File(directory, "fake-xmake.cmd")
        windowsFake.writeText("@echo off\r\necho %* >> \"$logPath\"\r\nexit /b 0\r\n")
        val posixFake = File(directory, "fake-xmake.sh")
        posixFake.writeText("#!/bin/sh\necho \"\$@\" >> '$logPath'\nexit 0\n")
        posixFake.setExecutable(true)
        return if (isWindowsTestHost) windowsFake.path else posixFake.path
    }

    fun testASaveRefreshesTheProjectWithAtMostFourXmakeProcesses() {
        withConfiguredProject { script, catalog ->
            val changes = mutableSetOf<XMakeInfoChange>()
            project.messageBus.connect(testRootDisposable).subscribe(
                XMakeInfoManager.TOPIC,
                XMakeInfoManager.Listener { changes.add(it) },
            )
            WriteCommandAction.runWriteCommandAction(project) {
                VfsUtil.saveText(script, VfsUtil.loadText(script) + "-- saved\n")
            }

            val required = refreshCommands()
            awaitCommands("saving xmake.lua", catalog, required)
            val commands = invocations()
            assertTrue("One save started ${commands.size} processes: $commands", commands.size <= 4)
            // Trust already configured this profile. A comment-only edit need not
            // cost a separate configure, but it must still refresh all three consumers.
            assertEquals(required, (commands - CONFIGURE).sorted())

            // A debounced request can still be outside the queue. Keep watching for
            // another 2.5 seconds even if the three refreshes have already finished.
            val settled = TimeSource.Monotonic.markNow()
            val length = invocationLog.length()
            PlatformTestUtil.waitWithEventsDispatching("checking for an extra xmake process", {
                invocationLog.length() != length || settled.elapsedNow() >= 2_500.milliseconds
            }, 30)

            assertEquals("Unexpected refresh trigger", setOf(XMakeInfoChange.PROJECT_SCRIPT), changes)
            assertEquals("Another command started after the refreshes finished", commands, invocations())
        }
    }

    private fun withConfiguredProject(test: (VirtualFile, XMakeRuntimeCatalogService) -> Unit) {
        val profiles = project.xmakeBuildProfiles
        val originalProfiles = profiles.profiles
        val toolkit = Toolkit(name = "fake xmake", host = ToolkitHost(LOCAL), path = fakeXmakeLog())
        val scriptFile = File(directory, "xmake.lua").apply { writeText("set_project(\"save cost\")\n") }

        // Assemble the project before allowing any of the listeners to run xmake.
        // Trust starts one initial refresh for each of the three services.
        project.withInitiallyUntrustedProject {
            val lifetime = Disposer.newDisposable()
            try {
                installLocalToolkit(toolkit, lifetime)
                val catalog = project.service<XMakeCatalogSource>() as XMakeRuntimeCatalogService
                project.service<XMakeInfoManager>()
                project.service<XMakeCompileCommandsSynchronizer>()
                val profile = XMakeBuildProfile(name = "p", toolkitId = toolkit.id)
                profiles.replaceProfiles(listOf(profile))
                val script = awaitScript(scriptFile)
                project.withTemporaryXMakeDirectory(directory) {
                    check(profile.resolveToolkit(project)?.isAvailable == true) {
                        "The save-cost profile cannot use ${toolkit.path}"
                    }
                    assertEquals("Commands before trust", emptyList<String>(), invocations())
                    TrustedProjects.setProjectTrusted(project, true)
                    try {
                        val initial = listOf(CONFIGURE) + refreshCommands()
                        awaitCommands("trusting the project", catalog, initial)
                        assertEquals("Initial project refresh", initial, invocations().sorted())
                        check(invocationLog.delete()) { "Cannot clear the setup commands in $invocationLog" }
                        test(script, catalog)
                    } finally {
                        // Restoring the directory and profiles must not launch more commands.
                        TrustedProjects.setProjectTrusted(project, false)
                    }
                }
            } finally {
                Disposer.dispose(lifetime)
                profiles.replaceProfiles(originalProfiles)
            }
        }
    }

    private fun awaitScript(file: File): VirtualFile {
        val files = LocalFileSystem.getInstance()
        var script: VirtualFile? = null
        PlatformTestUtil.waitWithEventsDispatching("the VFS did not find $file", {
            script = files.refreshAndFindFileByIoFile(file)
            script != null
        }, 30)
        return requireNotNull(script)
    }

    private fun refreshCommands(): List<String> = listOf(
        "l ${directory.invariantSeparatorsPath}/.idea/xmake/xmake-api-dump-v2.lua",
        "project -k compile_commands",
        "show -l toolchains --json",
    )

    private fun invocations(): List<String> =
        if (!invocationLog.isFile) emptyList()
        else invocationLog.readLines().map { it.trim().replace('\\', '/') }

    private fun awaitCommands(cause: String, catalog: XMakeRuntimeCatalogService, expected: List<String>) {
        PlatformTestUtil.waitWithEventsDispatching(
            { "Expected $expected after $cause, got ${invocations()}" },
            { !catalog.refreshPending && invocations().containsAll(expected) },
            30,
        )
        // The log records process start. All three services hold the same project
        // queue until their commands finish, so cross it before inspecting the final log.
        val barrier = project.xmakeExecutor.submit { Unit }
        PlatformTestUtil.waitWithEventsDispatching("commands after $cause still own the project queue", {
            barrier.isCompleted
        }, 30)
        assertFalse(barrier.isCancelled)
    }

    private companion object {
        const val CONFIGURE = "config -y -m release"

        private val isWindowsTestHost =
            System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)
    }
}
