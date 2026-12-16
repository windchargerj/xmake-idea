package io.xmake.lang.xmake.script.environment

import io.xmake.lang.xmake.script.modules.ModulePath

/** An import produces an environment binding and, when assigned, a separate return capture. */
data class ImportBinding(
    val modulePath: ModulePath,
    val bindingName: String? = null,
    val inheritsApis: Boolean = false,
    val rootDir: String? = null,
    val noLocal: Boolean = false,
    val isReturnCapture: Boolean = false
)
