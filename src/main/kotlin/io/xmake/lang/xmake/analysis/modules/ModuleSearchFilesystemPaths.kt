package io.xmake.lang.xmake.analysis.modules

import java.io.File

/** The paths module discovery uses on this machine: a root joined with a relative path, and a
 *  path made absolute and normalized with `/` as its separator. This is not a module path as
 *  xmake sees one (`ModulePath`), and not which directories are searched in which order. */
internal object ModuleSearchFilesystemPaths {

    fun pathOf(root: String, relativePath: String): String =
        normalizePath(File(root, relativePath).path)

    fun normalizePath(path: String): String =
        File(path).absoluteFile.normalize().path.replace('\\', '/')
}
