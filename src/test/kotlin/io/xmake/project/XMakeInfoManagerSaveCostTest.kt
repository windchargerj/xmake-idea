package io.xmake.project

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.project.directory.XMakeProjectDirectoryManager
import io.xmake.project.directory.XMakeProjectDirectoryState
import io.xmake.project.directory.hasXMakeProjectDirectorySource
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.profile.xmakeBuildProfiles
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType.LOCAL
import io.xmake.project.toolkit.ToolkitManager
import io.xmake.run.command.XMakeCompileCommandsSynchronizer
import java.io.File

/** What one save of the project's description costs in xmake invocations, under the default
 *  settings: the count is a fact of the save-triggered reactions (the catalogs' dump, the
 *  compile commands' configure and generate, the version-refusal listing), and this test
 *  answers it against a fake xmake that logs every command it is started with. */
class XMakeInfoManagerSaveCostTest : BasePlatformTestCase() {

    private lateinit var directory: File
    private lateinit var invocationLog: File

    override fun setUp() {
        super.setUp()
        // The save's VFS event must reach the project-scoped listeners, so the fake project
        // lives under the fixture's root, where the events are delivered.
        directory = File(requireNotNull(project.basePath), "xmake-save-cost").apply { mkdirs() }
        invocationLog = File(directory, "invocations.log")
    }

    override fun tearDown() {
        try {
            project.xmakeProjectDirectories.replaceState(XMakeProjectDirectoryState())
            project.xmakeBuildProfiles.replaceProfiles(listOf(XMakeBuildProfile.createDefault(project)))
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
        windowsFake.writeText("@echo off\r\necho %* >> $logPath\r\nexit /b 0\r\n")
        val posixFake = File(directory, "fake-xmake.sh")
        posixFake.writeText("#!/bin/sh\necho \"\$@\" >> '$logPath'\nexit 0\n")
        posixFake.setExecutable(true)
        return if (isWindowsTestHost) windowsFake.path else posixFake.path
    }

    fun testASaveOfTheDescriptionStartsFourXmakeProcessesUnderDefaultSettings() {
        val previousState = ToolkitManager.getInstance().state
        val toolkit = Toolkit(name = "fake xmake", host = ToolkitHost(LOCAL), path = fakeXmakeLog())
        try {
            ToolkitManager.getInstance().loadState(ToolkitManager.State().apply {
                registeredToolkits.add(toolkit)
                defaultToolkitId = toolkit.id
            })
            startReactions()
            File(directory, "xmake.lua").writeText("set_project(\"save cost\")\n")
            project.xmakeBuildProfiles.replaceProfiles(
                listOf(XMakeBuildProfile(name = "p", toolkitId = toolkit.id)),
            )
            project.xmakeProjectDirectories.replaceState(
                XMakeProjectDirectoryState(localDirectory = directory.path),
            )
            project.messageBus.syncPublisher(XMakeProjectDirectoryManager.TOPIC).projectDirectoryChanged()
            await { project.hasXMakeProjectDirectorySource }
            // The setup's own announcements ask xmake too; this test counts one save only.
            await { invocationLog.isFile }
            awaitQuiet()
            invocationLog.delete()

            val script = awaitFile { LocalFileSystem.getInstance().refreshAndFindFileByPath(File(directory, "xmake.lua").path) }
            WriteCommandAction.runWriteCommandAction(project) {
                VfsUtil.saveText(script, VfsUtil.loadText(script) + "-- saved\n")
            }

            // The four invocations may start slowly on a loaded machine; only a fifth one,
            // should it come, needs the wait for quiet.
            await { invocationCount() >= 4 }
            awaitQuiet()

            // The fake quotes every command verbatim; separators and echo's trailing blank
            // are the spellings of the command line, not the commands themselves.
            val invocations = invocationLog.readLines()
                .map { it.trim().replace('\\', '/') }
                .filter(String::isNotBlank)
                .sorted()
            val stagedDump = directory.path.replace('\\', '/') + "/.idea/xmake/xmake-api-dump-v2.lua"
            assertEquals(
                listOf(
                    "config -y -m release",
                    "l $stagedDump",
                    "project -k compile_commands",
                    "show -l toolchains --json",
                ),
                invocations,
            )
        } finally {
            ToolkitManager.getInstance().loadState(previousState)
        }
    }

    /** The services the save's reactions live in: none of them answers unless instantiated. */
    private fun startReactions() {
        project.service<XMakeCatalogSource>()
        project.service<XMakeInfoManager>()
        project.service<XMakeCompileCommandsSynchronizer>()
    }

    /** Waits for [condition]; fails when it never holds. */
    private fun await(condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + 30_000
        while (!condition() && System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(20)
        }
        assertTrue("timed out waiting for a test condition", condition())
        return true
    }

    /** Waits for the VFS to see [find], and returns what it found. */
    private fun awaitFile(find: () -> VirtualFile?): VirtualFile {
        await { find() != null }
        return find()!!
    }

    /** The invocations logged so far; none before the first one lands. */
    private fun invocationCount(): Int =
        if (invocationLog.isFile) invocationLog.readLines().count(String::isNotBlank) else 0

    /** Waits until the invocation log has stopped growing for well past the ask debounce. */
    private fun awaitQuiet() {
        var seen = invocationCount()
        var lastChange = System.currentTimeMillis()
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
            Thread.sleep(100)
            val now = invocationCount()
            if (now != seen) {
                seen = now
                lastChange = System.currentTimeMillis()
            } else if (System.currentTimeMillis() - lastChange > 2_500) {
                return
            }
        }
        fail("the xmake invocations never settled")
    }

    private companion object {
        private val isWindowsTestHost =
            System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)
    }
}
