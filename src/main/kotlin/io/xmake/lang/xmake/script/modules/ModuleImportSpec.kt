package io.xmake.lang.xmake.script.modules

/**
 * Plugin-current supported `import()` / `inherit()` request options, not the complete official option schema;
 * for example, `nocache` is not represented. `inheritsApis` is the current plugin flag, not a complete model
 * of arbitrary API inheritance.
 * Values are retained request facts, not effective binding or environment behavior.
 */
data class ModuleImportSpec(
    val modulePath: ModulePath,
    val configuredAlias: String? = null,
    val anonymous: Boolean = false,
    val inheritsApis: Boolean = false,
    val tryImport: Boolean = false,
    val noLocal: Boolean = false,
    val rootDir: String? = null
)
