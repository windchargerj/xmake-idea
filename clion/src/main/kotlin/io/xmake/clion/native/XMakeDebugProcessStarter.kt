/*!A Xmake integration in IntelliJ IDEA/Clion
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Copyright (C) 2015-present, Xmake Open Source Community.
 *
 * @file        XMakeDebugProcessStarter.kt
 *
 */

package io.xmake.clion.native

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.filters.ConsoleFilterProvider
import com.intellij.execution.filters.Filter
import com.intellij.execution.filters.TextConsoleBuilder
import com.intellij.execution.filters.TextConsoleBuilderFactory
import com.intellij.execution.process.BaseProcessHandler
import com.intellij.execution.wsl.WSLDistribution
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.project.Project
import com.intellij.xdebugger.XDebugProcess
import com.intellij.xdebugger.XDebugProcessStarter
import com.intellij.xdebugger.XDebugSession
import com.intellij.xdebugger.XDebugSessionListener
import com.jetbrains.cidr.execution.debugger.CidrLocalDebugProcess
import com.intellij.cidr.debugger.profiles.CidrDebugProfileManager
import com.jetbrains.cidr.execution.debugger.backend.DebuggerDriverConfiguration
import com.jetbrains.cidr.execution.debugger.backend.gdb.GDBDriverConfiguration
import com.jetbrains.cidr.execution.debugger.backend.lldb.LLDBDriverConfiguration
import com.jetbrains.cidr.execution.debugger.remote.CidrRemoteDebugParameters
import com.jetbrains.cidr.execution.debugger.remote.CidrRemoteGDBDebugProcess
import com.jetbrains.cidr.execution.debugger.remote.CidrRemotePathMapping
import com.jetbrains.cidr.system.HostMachine
import io.xmake.debug.XMakeDebugLaunch
import io.xmake.project.console.FileReferenceFilter
import io.xmake.clion.compdb.CompilerKnowledge
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.project.toolkit.wslDistributionOrNull
import io.xmake.run.command.projectModelToolkit
import java.io.File
import java.net.ServerSocket

private val Log = logger<XMakeDebugProcessStarter>()

/**
 * Starts the debugger for a launch: the CLion native process locally, and a gdbserver
 * session when the build toolkit lives on WSL or SSH.
 *
 * The remote path mirrors what CLion's own gdbserver launcher does
 * (`CidrRemoteDebugParameters` + `CidrRemoteGDBDebugProcess`): the debug server runs on
 * the build host, the debugger and its symbol file run where that host keeps them, and
 * the remote/local directories are paired through `CidrRemotePathMapping`.
 */
internal class XMakeDebugProcessStarter(
    private val launch: XMakeDebugLaunch,
) : XDebugProcessStarter() {

    override fun start(session: XDebugSession): XDebugProcess {
        val project = session.project
        val consoleBuilder = TextConsoleBuilderFactory.getInstance().createBuilder(project)
        consoleBuilder.addFilter(FileReferenceFilter(project))

        val toolkit = project.projectModelToolkit()
        val hostType = toolkit?.host?.type
        if (hostType == null || hostType == ToolkitHostType.LOCAL) {
            return CidrLocalDebugProcess(XMakeRunParameters(withLocalRunenvs(launch), project), session, consoleBuilder)
                .apply { start() }
        }
        return startRemote(session, consoleBuilder, toolkit)
    }

    /** The local debuggee inherits this process's environment, so `add` runenvs prepend
     *  to it exactly like `xmake run` prepends to the shell environment, and `set`
     *  replaces it; the user's own variables win over both. */
    private fun withLocalRunenvs(launch: XMakeDebugLaunch): XMakeDebugLaunch {
        val runenvs = launch.runenvs?.takeUnless { it.isEmpty } ?: return launch
        val applied = LinkedHashMap<String, String>()
        val separator = if (File.separatorChar == '\\') ";" else ":"
        for ((name, value) in runenvs.set) applied[name] = value
        for ((name, value) in runenvs.add) {
            val base = System.getenv(name)
            applied[name] = if (base.isNullOrBlank()) value else "$value$separator$base"
        }
        applied.putAll(launch.environment)
        return launch.copy(environment = applied)
    }

    /** The distribution of a WSL toolkit: the one that knows where its paths are. */
    private fun wslDistributionOf(toolkit: Toolkit): WSLDistribution =
        toolkit.host.wslDistributionOrNull() ?: throw ExecutionException("The WSL host backend is not available")

    /** Starts gdbserver on the build host and attaches a remote GDB session to it. */
    private fun startRemote(
        session: XDebugSession,
        consoleBuilder: TextConsoleBuilder,
        toolkit: Toolkit,
    ): XDebugProcess {
        val project = session.project
        val localExecutable = File(launch.executablePath)
        val host = hostMachineOf(project, null, toolkit)
        val remoteExecutable = launch.remoteExecutablePath ?: when (toolkit.host.type) {
            ToolkitHostType.WSL -> wslDistributionOf(toolkit).getWslPath(localExecutable.toPath())
                ?: throw ExecutionException("The target has no path inside the WSL distribution: $localExecutable")
            else -> throw ExecutionException(
                "The target has no path on the " + toolkit.host.type + " build host; rebuild it",
            )
        }
        // The host calls block: running them on the EDT is forbidden, so the session is
        // prepared under a modal progress while gdbserver starts in the background.
        var prepared: PreparedServer? = null
        var failure: Throwable? = null
        ProgressManager.getInstance().runProcessWithProgressSynchronously(
            {
                try {
                    val indicator = ProgressManager.getInstance().progressIndicator
                    indicator?.text = "Starting gdbserver on the " + toolkit.host.type + " build host"
                    requireDebugServer(host, toolkit)
                    // An SSH debugger runs beside gdbserver and reads the target there,
                    // so downloading a local symbol copy would be work nobody uses.
                    val symbolFile = if (toolkit.host.type == ToolkitHostType.SSH) {
                        localExecutable
                    } else {
                        ensureSymbolFile(toolkit, localExecutable)
                    }
                    // An SSH session runs its debugger on the build host, beside the
                    // server; the path must be the one that host knows.
                    val remoteGdb = if (toolkit.host.type == ToolkitHostType.SSH) {
                        requireGdb(host, toolkit)
                    } else {
                        null
                    }
                    val port = freePort()
                    val workDirectory = if (toolkit.host.type == ToolkitHostType.WSL &&
                        launch.workingDirectory.startsWith("/mnt/")
                    ) {
                        // The WSL host patches Windows paths into the distribution; a drvfs path
                        // arrives here in POSIX spelling and is translated back for that door.
                        wslDistributionOf(toolkit).getWindowsPath(launch.workingDirectory)
                    } else {
                        launch.workingDirectory
                    }
                    // Neither wsl.exe nor ssh forwards the local environment, and a
                    // remote `add` runenv cannot be flattened into a fixed value:
                    // PATH must be prepended to the value the build host already
                    // has. The command therefore runs through the host shell,
                    // which applies `set`/`add` like `xmake run` does and then
                    // execs the server in its own process.
                    val command = GeneralCommandLine("sh").withParameters(
                        "-c",
                        remoteExportScript(launch) + "exec " +
                            CompilerKnowledge.shellQuote("gdbserver") + " " +
                            CompilerKnowledge.shellQuote(":$port") + " " +
                            CompilerKnowledge.shellQuote(remoteExecutable) +
                            launch.arguments.joinToString("") { argument -> " " + CompilerKnowledge.shellQuote(argument) },
                    ).withWorkDirectory(workDirectory)
                    val handler = host.createProcessBuilder().build(command)
                    handler.startNotify()
                    waitUntilListening(host, port)
                    prepared = PreparedServer(handler, port, symbolFile, remoteGdb)
                } catch (error: Throwable) {
                    failure = error
                }
            },
            "Starting the debugger",
            true,
            project,
        )
        failure?.let { error ->
            throw if (error is ExecutionException) error else ExecutionException(error.message, error)
        }
        val server = prepared
            ?: throw ExecutionException("The debug server did not start on the " + toolkit.host.type + " host")
        val handler = server.handler
        session.addSessionListener(object : XDebugSessionListener {
            override fun sessionStopped() {
                // A remote host can kill the whole process tree; plain destroy only
                // closes the channel (WSL would leave gdbserver to self-exit on the
                // GDB disconnect, which works but is the slower path).
                val remote = host as? com.jetbrains.cidr.system.RemoteHost
                if (remote != null) {
                    runCatching { remote.killProcessTree(handler) }
                        .onFailure { Log.warn("Could not kill the gdbserver process tree", it) }
                } else {
                    runCatching { handler.destroyProcess() }
                        .onFailure { Log.warn("Could not stop the gdbserver process", it) }
                }
            }
        })

        Log.info(
            "Remote debug: host=" + toolkit.host.type + ", gdbserver=:" + server.port +
                ", remote=" + remoteExecutable + ", symbol=" + server.symbolFile.path,
        )
        val parameters = CidrRemoteDebugParameters(
            // IPv4 explicitly: gdbserver listens on IPv4, and with WSL's mirrored
            // networking "localhost" prefers ::1, where nothing is listening.
            "127.0.0.1:" + server.port,
            // An SSH debugger runs beside gdbserver, so it reads the target there; a
            // WSL debugger reaches the local copy through the platform's path mapping.
            if (toolkit.host.type == ToolkitHostType.SSH) remoteExecutable else server.symbolFile.path,
            "",
            pathMappings(project, toolkit, server.symbolFile),
            0,
            emptyList(),
        )
        return CidrRemoteGDBDebugProcess(
            server.remoteGdb
                ?.let { gdb -> RemoteGdbDriverConfiguration(host, gdb) }
                ?: debuggerDriver(project),
            parameters,
            session,
            consoleBuilder,
            EmptyConsoleFilterProvider,
        ).apply { start() }
    }

    /** The shell statements that apply the target's run environments in the build
     *  host's shell, where `xmake run` would apply them: `set` replaces the host
     *  value, `add` prepends to it, and the user's own variables are applied last
     *  and win. Null when there is nothing to apply. */
    private fun remoteExportScript(launch: XMakeDebugLaunch): String {
        val runenvs = launch.runenvs?.takeUnless { it.isEmpty }
        return buildString {
            runenvs?.set?.forEach { (name, value) ->
                append("export ").append(name).append('=').append(CompilerKnowledge.shellQuote(value)).append("; ")
            }
            runenvs?.add?.forEach { (name, value) ->
                if (runenvs.set.containsKey(name)) return@forEach
                // `${NAME:+:}` keeps the value clean when the host never had the
                // variable, and prepends to it with a separator when it did.
                append("export ").append(name).append('=')
                    .append(CompilerKnowledge.shellQuote(value))
                    .append("\${").append(name).append(":+:}\"$").append(name).append("\"; ")
            }
            launch.environment.forEach { (name, value) ->
                append("export ").append(name).append('=').append(CompilerKnowledge.shellQuote(value)).append("; ")
            }
        }
    }

    /** A GDB on the build host: the driver command and its process both go through the
     *  host channel, so the debugger reads the target and the server from the same side. */
    private class RemoteGdbDriverConfiguration(
        private val host: HostMachine,
        private val gdbPath: String,
    ) : GDBDriverConfiguration() {
        protected override fun getGDBExecutablePath(): String = gdbPath

        override fun getHostMachine(): HostMachine = host

        override fun createDebugProcessHandler(
            commandLine: GeneralCommandLine,
        ): BaseProcessHandler<*> = host.createProcessBuilder().build(commandLine)
    }

    private class PreparedServer(
        val handler: BaseProcessHandler<*>,
        val port: Int,
        val symbolFile: File,
        /** The debugger to run on the build host; null when the local profile's one is used. */
        val remoteGdb: String?,
    )

    /** The debugger executable on the build host, when that host drives the session. */
    private fun requireGdb(host: HostMachine, toolkit: Toolkit): String {
        val probe = runCatching {
            host.runProcess(GeneralCommandLine("sh").withParameters("-c", "command -v gdb"), 10_000)
        }.getOrNull()
        val path = probe?.takeIf { !it.isTimeout && it.exitCode == 0 }?.stdout?.trim()
        if (path.isNullOrBlank()) {
            throw ExecutionException(
                "gdb is not installed on the " + toolkit.host.type +
                    " build host; install it with `apt install gdb` and try again.",
            )
        }
        return path.lineSequence().first()
    }

    /** The local file the debugger reads symbols from. A WSL build output already exists
     *  on drvfs; a missing one means the target was not built. SSH sessions pass the
     *  target's remote path to gdb instead and never ask for a local copy. */
    private fun ensureSymbolFile(toolkit: Toolkit, localExecutable: File): File {
        if (localExecutable.isFile) return localExecutable
        throw ExecutionException(
            "The target '" + localExecutable.path + "' does not exist on the " +
                toolkit.host.type + " build host; build it before debugging",
        )
    }

    /** The directory pair CLion pairs remote frames with local sources: the build ran
     *  in the project directory on the host, and the files are edited in the local copy. */
    private fun pathMappings(project: Project, toolkit: Toolkit, symbolFile: File): List<CidrRemotePathMapping> {
        val remoteRoot = runCatching { project.xmakeProjectDirectories.resolveProjectDirectory(toolkit) }
            .getOrNull() ?: return emptyList()
        val localRoot = runCatching { project.xmakeProjectDirectories.resolveLocalSyncDirectory() }
            .getOrNull()?.let(::File)
            ?: symbolFile.parentFile?.parentFile
            ?: return emptyList()
        return listOf(CidrRemotePathMapping(remoteRoot, localRoot.path))
    }

    /** gdbserver is spawned asynchronously through the host channel: the debugger must
     *  not connect before the listening socket exists, or the first connect is refused
     *  and the session never recovers. */
    private fun waitUntilListening(host: HostMachine, port: Int, timeoutMs: Long = 10_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val probe = GeneralCommandLine("sh").withParameters(
            "-c",
            "ss -ltn 2>/dev/null | grep -q ':$port ' || " +
                "(command -v nc >/dev/null && nc -z 127.0.0.1 $port)",
        )
        while (System.currentTimeMillis() < deadline) {
            val output = runCatching { host.runProcess(probe, 3_000) }.getOrNull()
            if (output != null && !output.isTimeout && output.exitCode == 0) return
            Thread.sleep(100)
        }
        throw ExecutionException("gdbserver did not start listening on port $port")
    }

    /** The build host must provide a gdbserver; without it the session cannot attach. */
    private fun requireDebugServer(host: HostMachine, toolkit: Toolkit) {
        val probe = runCatching {
            host.runProcess(GeneralCommandLine("sh").withParameters("-c", "command -v gdbserver"), 10_000)
        }.getOrNull()
        val found = probe != null && !probe.isTimeout && probe.stdout.isNotBlank()
        if (!found) {
            throw ExecutionException(
                "gdbserver is not installed on the " + toolkit.host.type +
                    " build host. CLion's remote debugging needs it; install it with " +
                    "`apt install gdbserver` (or the distribution's equivalent) and try again.",
            )
        }
    }

    /** The driver of the user's current CLion debug profile — the same door
     *  XMakeRunParameters uses — so the profile (GDB/LLDB, its options) really applies.
     *  Falls back to the bundled LLDB when no profile resolves. The driver is built
     *  with the model environment: a remote session's debugger runs on the build host,
     *  beside gdbserver, so it reads the target's symbols where they were produced. */
    private fun debuggerDriver(project: Project): DebuggerDriverConfiguration {
        val environment = project.serviceIfCreated<XMakeWorkspace>()?.debuggerEnvironment(launch.targetName)
        if (environment != null) {
            val byProfile = runCatching {
                val manager = CidrDebugProfileManager.getInstance()
                val profile = manager.getCurrentDebugProfile(project)
                    ?: manager.getDebugProfiles(project).firstOrNull()
                    ?: return@runCatching null
                profile.createDriverConfiguration(project, false, false, environment)
            }.onFailure { Log.warn("Could not build the debug profile driver", it) }.getOrNull()
            if (byProfile != null) return byProfile
        }
        return LLDBDriverConfiguration()
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private object EmptyConsoleFilterProvider : ConsoleFilterProvider {
        override fun getDefaultFilters(project: Project): Array<Filter> = emptyArray()
    }
}
