package io.xmake.project.directory

import com.intellij.openapi.vfs.VfsUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.profile.xmakeBuildProfiles
import io.xmake.project.toolkit.Toolkit
import java.nio.file.Files
import java.nio.file.Path

class XMakeBuildDirectoryExclusionsTest : BasePlatformTestCase() {
    private val root: Path get() = Path.of(requireNotNull(project.basePath))
    private val local = Toolkit(path = "xmake")

    override fun setUp() {
        super.setUp()
        project.registerOrReplaceServiceInstance(
            XMakeProjectDirectoryManager::class.java,
            XMakeProjectDirectoryManager(project),
            testRootDisposable,
        )
    }

    fun testAnIdeRootAloneIsASyncDestinationButHasNoXmakeExclusions() {
        val directories = project.xmakeProjectDirectories
        assertFalse(project.hasRootXMakeLua)
        assertEquals(root, Path.of(directories.resolveLocalSyncDirectory()))
        assertFalse(directories.canResolve(local))
        assertTrue(XMakeBuildDirectoryExclusions.buildDirectoryUrls(project).isEmpty())
        assertTrue(XMakeBuildDirectoryExclusions.excludedDirectoryUrls(project).isEmpty())
    }

    fun testRootScriptEnablesBuildAndCacheExclusions() {
        val script = Files.createFile(Files.createDirectories(root).resolve("xmake.lua"))
        try {
            assertEquals(root, Path.of(project.xmakeProjectDirectories.resolveProjectDirectory(local)))
            assertEquals(
                listOf(root.resolve("build"), root.resolve(".xmake")),
                XMakeBuildDirectoryExclusions.excludedDirectoryUrls(project).paths(),
            )
        } finally {
            Files.delete(script)
        }
    }

    fun testExplicitSyncDirectoryOwnsRelativeBuildPathsBeforeTheFirstCopy() {
        val sync = root.resolve("sources")
        val absolute = root.resolve("outside")
        project.xmakeProjectDirectories.loadState(XMakeProjectDirectoryState(localDirectory = sync.toString()))
        configureInitialProjectDirectory(project, root)
        assertEquals(sync, Path.of(project.xmakeProjectDirectories.resolveLocalSyncDirectory()))
        val profiles = project.xmakeBuildProfiles
        val original = profiles.profiles
        try {
            profiles.replaceProfiles(
                listOf(
                    XMakeBuildProfile(name = "debug", buildDirectory = "out"),
                    XMakeBuildProfile(name = "release", buildDirectory = "out"),
                    XMakeBuildProfile(name = "other", buildDirectory = absolute.toString()),
                ),
            )
            val builds = listOf(sync.resolve("out"), absolute)
            assertEquals(builds, XMakeBuildDirectoryExclusions.buildDirectoryUrls(project).paths())
            assertEquals(
                builds + listOf(sync.resolve(".xmake")),
                XMakeBuildDirectoryExclusions.excludedDirectoryUrls(project).paths(),
            )
        } finally {
            profiles.replaceProfiles(original)
        }
    }

    fun testSshOnlyProjectExcludesTheLocalCopy() {
        val remote = XMakeProjectDirectoryState.HostDirectory("SSH:user@host:22", "/home/user/app")
        project.xmakeProjectDirectories.loadState(XMakeProjectDirectoryState(hostDirectories = mutableListOf(remote)))

        assertEquals(
            listOf(root.resolve("build"), root.resolve(".xmake")),
            XMakeBuildDirectoryExclusions.excludedDirectoryUrls(project).paths(),
        )
    }

    private fun List<String>.paths(): List<Path> = map { Path.of(VfsUtil.urlToPath(it)) }
}
