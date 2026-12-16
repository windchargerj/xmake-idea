package io.xmake.lang.xmake.script.modules

/** Options read from `import` or `inherit` before resolving the module or choosing binding names. */
data class ModuleImportSpec(
    val modulePath: ModulePath,
    val configuredAlias: String? = null,
    val anonymous: Boolean = false,
    val inheritsApis: Boolean = false,
    val tryImport: Boolean = false,
    val noLocal: Boolean = false,
    val rootDir: String? = null
)
