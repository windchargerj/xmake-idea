package io.xmake.lang.xmake.description.scope

/** The keys of the table a scope is defined with, `target("demo", {kind = "binary"})`, and
 *  the API of the scope each stands for. */
internal object ScopeTableKeys {

    private val tableKeyPrefixes = listOf("set_", "add_", "on_")

    /** The API a key of a scope table stands for, tried the way xmake tries it: `set_`, then
     *  `add_`, then `on_`, then the key itself. Null when no API of the scope answers to it. */
    fun apiForTableKey(key: String, apiNames: Set<String>): String? =
        tableKeyPrefixes.firstNotNullOfOrNull { prefix -> (prefix + key).takeIf { it in apiNames } }
            ?: key.takeIf { it in apiNames }

    /** The key offered for an API of a scope: `showmenu` for `set_showmenu`. An API with neither
     *  the `set_` nor the `add_` prefix keeps its name, as `on_load` does. */
    fun tableKeyForApi(apiName: String): String {
        val prefix = tableKeyPrefixes.take(2).firstOrNull { apiName.startsWith(it) } ?: return apiName
        return apiName.removePrefix(prefix)
    }
}
