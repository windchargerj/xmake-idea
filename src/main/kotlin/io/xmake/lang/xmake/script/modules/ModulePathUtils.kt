package io.xmake.lang.xmake.script.modules

object ModulePathUtils {

    fun parse(path: String): List<String> = path.split(".")

    /** Each leading dot climbs one directory. Subsequent dots separate module names. */
    fun moduleSubpath(modulePath: String): String {
        val name = modulePath.trimStart('.')
        val parents = "../".repeat(modulePath.length - name.length)
        return (parents + name.replace('.', '/')).trimEnd('/')
    }

    fun childModules(paths: Set<String>, parentPath: String): List<String> {
        val prefix = parentPath.normalizeModulePrefix()
        return paths.asSequence()
            .mapNotNull { module -> module.directChildName(prefix) }
            .distinct()
            .sorted()
            .toList()
    }

    private fun String.normalizeModulePrefix(): String =
        when {
            isEmpty() -> ""
            endsWith('.') -> this
            else -> "$this."
        }

    private fun String.directChildName(prefix: String): String? {
        if (!startsWith(prefix)) return null
        return removePrefix(prefix).substringBefore('.').takeIf { it.isNotEmpty() }
    }
}
