package io.xmake.project.directory

import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.openapi.project.Project
import com.intellij.util.IncorrectOperationException
import io.xmake.lang.xmake.catalog.XMAKE_LUA_FILE_NAME
import io.xmake.utils.path.WorkingDirectoryResolver
import io.xmake.utils.path.requireExistingLocalDirectory
import java.nio.file.Files
import java.nio.file.Path

internal fun validateAbsoluteHostDirectory(hostDirectoryPath: String): String {
    // The host kind is not known here, so the message names the rule alone.
    if (!hostDirectoryPath.startsWith('/')) {
        throw RuntimeConfigurationError("XMake project directory must be an absolute host path")
    }
    return hostDirectoryPath
}

internal fun validateLocalDirectory(project: Project, directory: String): String {
    val resolvedDirectoryPath = try {
        WorkingDirectoryResolver.resolveValidated(project, directory)
    } catch (error: IncorrectOperationException) {
        throw RuntimeConfigurationError(error.localizedMessage ?: "XMake project directory contains invalid macros")
    }
    val directoryPath = Path.of(requireExistingLocalDirectory("XMake project directory", resolvedDirectoryPath))
    if (!Files.isRegularFile(directoryPath.resolve(XMAKE_LUA_FILE_NAME))) {
        throw RuntimeConfigurationError(
            "XMake project directory does not contain a root xmake.lua file: $resolvedDirectoryPath"
        )
    }
    return resolvedDirectoryPath
}
