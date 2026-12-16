package io.xmake.project.language

import io.xmake.run.command.RemotePathMapper
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** Omit unmappable files and directories from lists. Single paths use an empty string when unavailable. */
internal fun XMakeApis.withLocalPaths(mapper: RemotePathMapper): XMakeApis = copy(
    installLayout = installLayout?.toLocal(mapper),
    descriptionFiles = descriptionFiles.mapNotNull { mapToLocalPath(it, mapper) },
)

internal fun XMakeInstallLayout.toLocal(mapper: RemotePathMapper): XMakeInstallLayout =
    XMakeInstallLayout(
        programDirectory = mapToLocalPath(programDirectory, mapper).orEmpty(),
        programFile = mapToLocalPath(programFile, mapper).orEmpty(),
        globalDirectory = mapToLocalPath(globalDirectory, mapper).orEmpty(),
        builtinIncludesDirectory = mapToLocalPath(builtinIncludesDirectory, mapper).orEmpty(),
        moduleDirectories = moduleDirectories.mapNotNull { mapToLocalPath(it, mapper) },
    )

private fun mapToLocalPath(rawPath: String, mapper: RemotePathMapper): String? {
    if (rawPath.isBlank()) return null
    val path = try {
        Path.of(rawPath)
    } catch (_: InvalidPathException) {
        return null
    }
    return mapper.toLocal(path)?.toString()?.takeIf { it.isNotBlank() }
}
