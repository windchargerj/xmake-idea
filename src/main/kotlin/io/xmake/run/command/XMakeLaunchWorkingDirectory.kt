package io.xmake.run.command

import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.openapi.project.Project
import com.intellij.util.IncorrectOperationException
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.utils.path.WorkingDirectoryResolver
import io.xmake.utils.path.requireAbsoluteHostDirectory
import io.xmake.utils.path.requireExistingLocalDirectory

internal fun resolveLaunchWorkingDirectory(
    project: Project,
    toolkit: Toolkit,
    configuredLaunchWorkingDirectory: String,
): String? {
    if (configuredLaunchWorkingDirectory.isBlank()) return null

    val resolvedLaunchWorkingDirectory = try {
        WorkingDirectoryResolver.resolve(project, configuredLaunchWorkingDirectory, toolkit)
    } catch (error: IncorrectOperationException) {
        throw RuntimeConfigurationError(error.localizedMessage ?: "Launch working directory contains invalid macros")
    }

    return when (toolkit.host.type) {
        ToolkitHostType.LOCAL -> requireExistingLocalDirectory("Launch working directory", resolvedLaunchWorkingDirectory)
        // The resolver demanded the absolute remote path for SSH before this read.
        ToolkitHostType.SSH -> resolvedLaunchWorkingDirectory
        ToolkitHostType.WSL ->
            requireAbsoluteHostDirectory("Launch working directory", ToolkitHostType.WSL, resolvedLaunchWorkingDirectory)
    }
}
