package io.xmake.lang.xmake.description.scope

/** These APIs accept a variable number of names. Only dependencies follow the active scope. */
internal object XMakeDeclaredNameArguments {
    private val fixedKinds = mapOf(
        "add_options" to "option",
        "set_options" to "option",
        "add_rules" to "rule",
        "set_rules" to "rule",
        "add_packages" to "package",
        "add_requires" to "package",
        "add_requireconfs" to "package",
    )

    val apis: Set<String> = fixedKinds.keys + "add_deps"

    fun entryKeywordOf(calleeName: String, scopeKind: String?): String? =
        if (calleeName == "add_deps") scopeKind else fixedKinds[calleeName]
}
