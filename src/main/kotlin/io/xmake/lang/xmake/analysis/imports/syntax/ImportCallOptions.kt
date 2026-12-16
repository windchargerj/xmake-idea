package io.xmake.lang.xmake.analysis.imports.syntax

import io.xmake.lang.xmake.script.modules.ModuleImportSpec
import io.xmake.lang.xmake.script.modules.ModulePath

internal data class ImportCallOptions(
    val alias: String? = null,
    val anonymous: Boolean = false,
    val inherit: Boolean = false,
    val tryImport: Boolean = false,
    val noLocal: Boolean = false,
    val rootDir: String? = null
) {
    /** The spec the options make of an `import` call. */
    fun toImportSpec(modulePath: String): ModuleImportSpec =
        toSpec(modulePath, inheritsApis = inherit)

    /** The spec of an `inherit` call, whose module is inherited whatever the options say. */
    fun toInheritedImportSpec(modulePath: String): ModuleImportSpec =
        toSpec(modulePath, inheritsApis = true)

    private fun toSpec(modulePath: String, inheritsApis: Boolean): ModuleImportSpec =
        ModuleImportSpec(
            modulePath = ModulePath(modulePath),
            configuredAlias = alias,
            anonymous = anonymous,
            inheritsApis = inheritsApis,
            tryImport = tryImport,
            noLocal = noLocal,
            rootDir = rootDir
        )
}
