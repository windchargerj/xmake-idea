package io.xmake.lang.xmake.description.scope

internal object ScopeTableKeys {

    private val propertyPrefixes = listOf("set_", "add_")
    private val tableKeyPrefixes = propertyPrefixes + "on_"

    /** Match xmake's lookup order before trying the literal key. */
    fun apiForTableKey(key: String, apiNames: Set<String>): String? =
        tableKeyPrefixes.firstNotNullOfOrNull { prefix -> (prefix + key).takeIf { it in apiNames } }
            ?: key.takeIf { it in apiNames }

    /** Completion keeps hook names such as `on_load` intact. */
    fun tableKeyForApi(apiName: String): String {
        val prefix = propertyPrefixes.firstOrNull { apiName.startsWith(it) } ?: return apiName
        return apiName.removePrefix(prefix)
    }
}
