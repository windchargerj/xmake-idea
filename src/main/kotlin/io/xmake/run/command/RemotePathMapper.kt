package io.xmake.run.command

import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.execution.wsl.WSLDistribution
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.io.FileUtilRt
import io.xmake.project.directory.xmakeProjectDirectories
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHostType
import java.nio.file.InvalidPathException
import java.nio.file.Path

fun interface RemotePathMapper {
    fun toLocal(remotePath: Path): Path?

    companion object {
        fun forToolkit(toolkit: Toolkit, workingDirectory: String, project: Project): RemotePathMapper = when (toolkit.host.type) {
            ToolkitHostType.LOCAL -> RemotePathMapper { it }

            ToolkitHostType.WSL -> WslMapper(toolkit.host.wslDistribution)

            ToolkitHostType.SSH -> SshMapper(workingDirectory, project)
        }
    }
}

private class WslMapper(private val distribution: WSLDistribution?) : RemotePathMapper {
    override fun toLocal(remotePath: Path): Path? {
        val posixPath = FileUtilRt.toSystemIndependentName(remotePath.toString())
        val windowsPath = try {
            distribution?.getWindowsPath(posixPath)
        } catch (unmappable: IllegalStateException) {
            // A path the distribution cannot place on this machine has no local entry.
            null
        }?.takeIf { it.isNotBlank() } ?: return null
        return try {
            Path.of(windowsPath)
        } catch (unspellable: InvalidPathException) {
            null
        }
    }
}

private class SshMapper(remoteRoot: String, project: Project) : RemotePathMapper {
    private val root = remoteRoot.trimEnd('/')
    private val localDirectory = try {
        Path.of(project.xmakeProjectDirectories.resolveLocalSyncDirectory()).normalize()
    } catch (_: RuntimeConfigurationError) {
        null
    } catch (_: InvalidPathException) {
        null
    }

    override fun toLocal(remotePath: Path): Path? {
        val localRoot = localDirectory ?: return null
        if (root.isEmpty()) return null
        val text = FileUtilRt.toSystemIndependentName(remotePath.toString())
        // The project directory itself maps to the local sync directory; a path under
        // it maps to the corresponding entry. Anything else has no local spelling.
        if (text == root) return localRoot
        val rootPrefix = "$root/"
        if (!text.startsWith(rootPrefix)) return null
        return try {
            localRoot.resolve(text.removePrefix(rootPrefix)).normalize().takeIf { it.startsWith(localRoot) }
        } catch (unspellable: InvalidPathException) {
            // A path this machine cannot spell has no local entry.
            null
        }
    }
}
