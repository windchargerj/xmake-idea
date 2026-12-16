package io.xmake.run.command

import com.intellij.execution.wsl.WSLDistribution
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.xmake.project.directory.XMakeProjectDirectoryState
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType
import java.nio.file.Path

class RemotePathMapperTest : BasePlatformTestCase() {

    fun testWslMapperPassesPosixPathsToDistribution() {
        val seenPaths = mutableListOf<String>()
        val distribution = object : WSLDistribution("Ubuntu") {
            override fun getWindowsPath(wslPath: String): String {
                seenPaths += wslPath
                return when {
                    wslPath.startsWith("/mnt/c/") -> "C:\\" + wslPath.removePrefix("/mnt/c/").replace('/', '\\')
                    else -> "\\\\wsl.localhost\\Ubuntu" + wslPath.replace('/', '\\')
                }
            }
        }
        val toolkit = Toolkit(
            name = "wsl-xmake",
            host = ToolkitHost.wsl(distribution),
            path = "/usr/local/bin/xmake",
        )
        val mapper = RemotePathMapper.forToolkit(toolkit, "", project)

        assertEquals(
            Path.of("C:\\tools\\xmake\\modules"),
            mapper.toLocal(Path.of("/mnt/c/tools/xmake/modules")),
        )
        assertEquals(
            Path.of("\\\\wsl.localhost\\Ubuntu\\usr\\local\\share\\xmake\\modules"),
            mapper.toLocal(Path.of("/usr/local/share/xmake/modules")),
        )
        assertEquals(
            listOf("/mnt/c/tools/xmake/modules", "/usr/local/share/xmake/modules"),
            seenPaths,
        )
    }

    fun testSshMapperReturnsNullForRemotePathsOutsideProjectAndEmptyRoot() {
        val toolkit = Toolkit(
            name = "ssh-xmake",
            host = ToolkitHost(ToolkitHostType.SSH, "user@host:22"),
            path = "/usr/local/bin/xmake",
        )

        val scopedMapper = RemotePathMapper.forToolkit(toolkit, "/home/dev/project", project)
        assertNull(scopedMapper.toLocal(Path.of("/usr/local/share/xmake/modules")))

        val emptyRootMapper = RemotePathMapper.forToolkit(toolkit, "", project)
        assertNull(emptyRootMapper.toLocal(Path.of("/usr/local/share/xmake/modules")))
    }

    fun testSshMappingStaysInsideTheSyncDirectoryOfTheOriginalCommand() {
        val directories = project.xmakeProjectDirectories
        val original = directories.state
        val local = Path.of(requireNotNull(project.basePath)).resolve("sync").normalize()
        val toolkit = Toolkit(host = ToolkitHost(ToolkitHostType.SSH, "user@host:22"), path = "/bin/xmake")
        try {
            directories.replaceState(XMakeProjectDirectoryState(localDirectory = local.toString()))
            val mapper = RemotePathMapper.forToolkit(toolkit, "/remote/project/", project)
            directories.replaceState(XMakeProjectDirectoryState(localDirectory = local.resolveSibling("other").toString()))

            assertEquals(local, mapper.toLocal(Path.of("/remote/project")))
            assertEquals(local.resolve("xmake.lua"), mapper.toLocal(Path.of("/remote/project/src/../xmake.lua")))
            assertNull(mapper.toLocal(Path.of("/remote/project/../outside/xmake.lua")))
            assertNull(mapper.toLocal(Path.of("/remote/project-other/xmake.lua")))
        } finally {
            directories.replaceState(original)
        }
    }
}
