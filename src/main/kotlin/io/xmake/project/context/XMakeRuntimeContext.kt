package io.xmake.project.context

import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.openapi.project.Project
import io.xmake.project.directory.validateLocalDirectory
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.run.command.RemotePathMapper
import io.xmake.run.target.XMakeProfileSelection
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** Values captured from the commands that actually run. No mutable host backend escapes. */
internal data class XMakeCommandEnvironment(
    val toolkitId: String,
    val host: ToolkitHost.Id,
    val sshConfigId: String?,
    val executable: String,
    val version: String,
    val projectDirectory: String,
    val configurationDirectory: String,
) {
    constructor(toolkit: Toolkit, projectDirectory: String, configurationDirectory: String) : this(
        toolkit.id,
        toolkit.host.id,
        toolkit.host.sshConfig?.id,
        toolkit.path,
        toolkit.version,
        projectDirectory,
        configurationDirectory,
    )
}

/** Local paths are resolved once on the refresh worker, never by language queries. */
internal data class XMakeRuntimeContext(
    val selection: XMakeProfileSelection,
    val commands: XMakeCommandEnvironment?,
    val localProjectDirectory: String?,
) {
    val allowHostFallback: Boolean
        get() = (!selection.hasProfiles || selection.profile != null) && selection.profile?.toolkitId == null &&
            commands == null && localProjectDirectory != null
}

internal fun XMakeCommandEnvironment.runtimeContext(
    selection: XMakeProfileSelection,
    mapper: RemotePathMapper,
): XMakeRuntimeContext {
    val local = try {
        mapper.toLocal(Path.of(projectDirectory))
            ?.takeIf { it.isAbsolute && Files.isDirectory(it) && Files.isReadable(it) }
    } catch (_: InvalidPathException) {
        // A valid remote project path need not be representable by the IDE host.
        null
    }
    return XMakeRuntimeContext(selection, this, local?.toString())
}

internal fun Project.contextWithoutToolkit(selection: XMakeProfileSelection): XMakeRuntimeContext {
    val directory = xmakeProjectDirectories.state
    val local = if (selection.profile?.toolkitId == null && directory.hostDirectories.isEmpty()) {
        val path = directory.localDirectory.ifBlank { basePath }
        try {
            path?.let { validateLocalDirectory(this, it) }?.takeIf { Files.isReadable(Path.of(it)) }
        } catch (_: RuntimeConfigurationError) {
            null
        }
    } else null
    return XMakeRuntimeContext(selection, null, local)
}
