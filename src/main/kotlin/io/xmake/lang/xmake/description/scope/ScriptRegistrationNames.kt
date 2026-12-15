package io.xmake.lang.xmake.description.scope

/** xmake registers every `on_`, `before_` and `after_` API as a script run later in a sandbox
 *  (`interpreter:api_define`). */
internal fun isScriptRegistration(functionName: String): Boolean =
    functionName.startsWith("on_") || functionName.startsWith("before_") || functionName.startsWith("after_")
