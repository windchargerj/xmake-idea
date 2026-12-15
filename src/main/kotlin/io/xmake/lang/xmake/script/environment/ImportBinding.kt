package io.xmake.lang.xmake.script.environment

import io.xmake.lang.xmake.script.modules.ModulePath

/**
 * One `import` call: the module it loads, the name it binds in the importing scope (the alias, the
 * module name, `_super` for an inherited import, or the local capturing the return value; an
 * anonymous import binds none; an inherited one also puts its functions in the scope) and its
 * options.
 */
data class ImportBinding(
    val modulePath: ModulePath,
    val bindingName: String? = null,
    val inheritsApis: Boolean = false,
    val rootDir: String? = null,
    val noLocal: Boolean = false,
    val isReturnCapture: Boolean = false
)
