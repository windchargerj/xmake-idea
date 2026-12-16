package io.xmake.lang.xmake.description.scope

/** Argument positions that refer to project declarations, shared by completion and the name index. */
internal object XMakeDeclaredNameArguments {

    private class Rule(
        val entryKeyword: (scopeKind: String?) -> String?,
        val isNameAt: (ordinal: Int) -> Boolean = { true },
        val isArrayNameAt: (ordinal: Int) -> Boolean = isNameAt,
    )

    private val rules = linkedMapOf(
        // Dependencies use the enclosing kind, with no implicit target fallback.
        "add_deps" to Rule(entryKeyword = { it }, isArrayNameAt = { false }),
        "add_options" to Rule(entryKeyword = { "option" }),
        "set_options" to Rule(entryKeyword = { "option" }),
        "add_rules" to Rule(entryKeyword = { "rule" }),
        "set_rules" to Rule(entryKeyword = { "rule" }),
        "add_packages" to Rule(entryKeyword = { "package" }),
        "add_requires" to Rule(entryKeyword = { "package" }),
        "add_requireconfs" to Rule(entryKeyword = { "package" }, isNameAt = { it == 0 }),
    )

    val apis: Set<String> get() = rules.keys

    fun entryKeywordOf(calleeName: String, scopeKind: String?): String? =
        rules[calleeName]?.entryKeyword?.invoke(scopeKind)

    fun isTopLevelNameAt(calleeName: String, ordinal: Int): Boolean =
        rules[calleeName]?.isNameAt?.invoke(ordinal) == true

    fun isArrayNameAt(calleeName: String, ordinal: Int): Boolean =
        rules[calleeName]?.isArrayNameAt?.invoke(ordinal) == true
}
