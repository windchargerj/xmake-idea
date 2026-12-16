package io.xmake.lang.xmake.script.environment

import io.xmake.lang.xmake.script.modules.ModulePath

/** The environment and the Lua assignment can bind different names for one import call. */
data class ImportBinding(
    val modulePath: ModulePath,
    val receiverName: String? = null,
    val inheritsApis: Boolean = false,
    val rootDir: String? = null,
    val noLocal: Boolean = false,
    val captureName: String? = null
)
