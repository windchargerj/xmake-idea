package io.xmake.run.command

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.wsl.WSLDistribution
import com.intellij.openapi.extensions.ExtensionPointName
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.ssh.config.unified.SshConfig
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.xmake.project.directory.XMakeProjectDirectoryState
import io.xmake.project.directory.ui.DirectoryBrowser
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.profile.XMakeBuildProfile
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.utils.execute.SyncDirection
import io.xmake.utils.extension.ToolkitHostExtension
import java.awt.event.ActionListener
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class XMakeCommandFactoryTest : BasePlatformTestCase() {

    private lateinit var root: File

    override fun setUp() {
        super.setUp()
        root = Files.createTempDirectory("xmake-staged-").toFile()
        File(root, "xmake.lua").writeText("set_project(\"demo\")")
    }

    override fun tearDown() {
        try {
            project.xmakeProjectDirectories.replaceState(XMakeProjectDirectoryState())
            root.deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    fun testTheApiDumpIsStagedInTheProjectDirectoryForALocalToolkit() {
        useLocalProject()
        val command = factory(Toolkit(name = "xmake", path = "xmake")).createApiDump()

        val parameters = command.commandLine.parametersList.list
        assertEquals(listOf("l", parameters.last()), parameters.takeLast(2))
        assertTrue(parameters.last(), parameters.last().replace('\\', '/').endsWith("/.idea/xmake/xmake-api-dump-v2.lua"))
        assertEquals(dumpScript, File(parameters.last()).readText())
    }

    fun testAStagedScriptReachesAProjectInsideTheDistributionThroughItsShare() {
        useLocalProject()
        // WSL translates Windows paths and accepts POSIX paths as they are.
        val distributionRoot = "/home/test/project"
        val projectPath = if (File.separatorChar == '\\') distributionRoot else root.path
        val scriptPath = "$projectPath/.idea/xmake/targetpath.lua"
        // Keep the share separate so a direct write to the project cannot satisfy the assertion.
        val staged = File(root, "share/.idea/xmake/targetpath.lua")
        val distribution = object : WSLDistribution("Ubuntu") {
            override fun getWslPath(windowsPath: Path): String = distributionRoot

            override fun getWindowsPath(wslPath: String): String {
                assertEquals(scriptPath, wslPath)
                return staged.path
            }
        }
        val command = factory(
            Toolkit(name = "wsl-xmake", host = ToolkitHost.wsl(distribution), path = "/usr/bin/xmake"),
        ).createTargetPathQuery("demo")

        assertEquals(listOf("l", scriptPath, "demo"), command.commandLine.parametersList.list.takeLast(3))
        assertTrue("the script is written through the distribution's answer", staged.isFile)
    }

    /** An SSH host reads the project directory only there: the script is written to it through
     *  the host's shell before xmake runs it. */
    fun testAStagedScriptIsWrittenToTheSshHostsProjectDirectory() {
        val host = ToolkitHost.ssh(SshConfig().apply {
            setHost("host")
            setUsername("dev")
        })
        val remoteDirectory = "/home/dev/proj"
        project.xmakeProjectDirectories.replaceState(
            XMakeProjectDirectoryState(
                hostDirectories = mutableListOf(
                    XMakeProjectDirectoryState.HostDirectory(hostId = host.id.canonical, directory = remoteDirectory),
                ),
            ),
        )
        val ssh = RecordingSshHost()

        withSshHost(ssh) {
            val command = factory(Toolkit(name = "ssh-xmake", host = host, path = "/usr/local/bin/xmake")).createApiDump()
            assertEquals(
                listOf("l", "$remoteDirectory/.idea/xmake/xmake-api-dump-v2.lua"),
                command.commandLine.parametersList.list.takeLast(2),
            )
        }

        val written = ssh.commands.single()
        assertEquals("sh", written.exePath)
        assertEquals("-c", written.parametersList.list[0])
        val shell = written.parametersList.list[1]
        val staged = "$remoteDirectory/.idea/xmake/xmake-api-dump-v2.lua"
        // The path and the payload travel as positional parameters: nothing in either is the
        // shell's to expand, quote or split.
        assertEquals(listOf("sh", staged, base64Of(dumpScript)), written.parametersList.list.drop(2))
        assertTrue(shell, shell.contains("\"\$1\""))
        assertTrue(shell, shell.contains("\"\$2\""))
        assertEquals(dumpScript, String(Base64.getDecoder().decode(written.parametersList.list[4]), Charsets.UTF_8))
    }

    /** A project directory may hold a quote or a `$`: neither is the shell's to read, because
     *  both reach the host's shell as arguments rather than as part of a command string. */
    fun testAnSshPathWithShellSyntaxIsStagedAsAnArgument() {
        val host = ToolkitHost.ssh(SshConfig().apply {
            setHost("host")
            setUsername("dev")
        })
        val remoteDirectory = "/home/dev/it's a \$dir"
        project.xmakeProjectDirectories.replaceState(
            XMakeProjectDirectoryState(
                hostDirectories = mutableListOf(
                    XMakeProjectDirectoryState.HostDirectory(hostId = host.id.canonical, directory = remoteDirectory),
                ),
            ),
        )
        val ssh = RecordingSshHost()

        withSshHost(ssh) {
            factory(Toolkit(name = "ssh-xmake", host = host, path = "/usr/local/bin/xmake")).createApiDump()
        }

        val written = ssh.commands.single()
        val staged = "$remoteDirectory/.idea/xmake/xmake-api-dump-v2.lua"
        assertEquals(listOf("sh", staged, base64Of(dumpScript)), written.parametersList.list.drop(2))
        // Nothing of the path is in the command string the shell reads, so no quote in the
        // directory can end the string early and no `$` is expanded; the shell reads `$1`.
        val shell = written.parametersList.list[1]
        assertFalse(shell, shell.contains(remoteDirectory))
        assertTrue(shell, shell.contains("\"\$1\""))
    }

    private fun base64Of(text: String): String =
        Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

    private fun useLocalProject() {
        project.xmakeProjectDirectories.replaceState(XMakeProjectDirectoryState(localDirectory = root.path))
    }

    private fun factory(toolkit: Toolkit): XMakeCommandFactory = XMakeCommandFactory(project, XMakeBuildProfile(), toolkit)

    /** The bundled dump script, as the factory stages it. */
    private val dumpScript: String by lazy {
        javaClass.getResourceAsStream("/scripts/xmake-api-dump-v2.lua")!!.readBytes().decodeToString()
    }

    /** The SSH host extension of the plugin gives way to [fake] inside [action]; the
     *  plugin's own extension returns when the test is torn down. */
    private fun withSshHost(fake: ToolkitHostExtension, action: () -> Unit) {
        val point = HOST_EXTENSIONS.point
        point.extensionList.filter { it.hostType == ToolkitHostType.SSH }.forEach { own ->
            point.unregisterExtension(own)
            Disposer.register(testRootDisposable) { point.registerExtension(own) }
        }
        point.registerExtension(fake, testRootDisposable)
        action()
    }

    private companion object {
        val HOST_EXTENSIONS = ExtensionPointName.create<ToolkitHostExtension>("io.xmake.toolkitHostExtension")
    }
}

/** An SSH host that runs nothing: it keeps the command lines it was asked to start. */
private class RecordingSshHost : ToolkitHostExtension {
    val commands = mutableListOf<GeneralCommandLine>()

    override val hostType: ToolkitHostType = ToolkitHostType.SSH

    override fun getHosts(project: Project?): List<ToolkitHost> = emptyList()

    override suspend fun syncProject(
        host: ToolkitHost,
        direction: SyncDirection,
        hostDirectoryPath: String,
        localDirectoryPath: String,
    ) = Unit

    override fun startProcess(host: ToolkitHost, command: GeneralCommandLine): Process {
        commands += command
        return object : Process() {
            override fun getOutputStream(): OutputStream = ByteArrayOutputStream()

            override fun getInputStream(): InputStream = ByteArrayInputStream(ByteArray(0))

            override fun getErrorStream(): InputStream = ByteArrayInputStream(ByteArray(0))

            override fun waitFor(): Int = 0

            override fun exitValue(): Int = 0

            override fun destroy() = Unit
        }
    }

    override fun createBrowseListener(browser: DirectoryBrowser, host: ToolkitHost): ActionListener = ActionListener {}
}
