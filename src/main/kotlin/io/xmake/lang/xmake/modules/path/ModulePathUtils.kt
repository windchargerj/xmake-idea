package io.xmake.lang.xmake.modules.path

object ModulePathUtils {

    fun parse(path: String): List<String> = path.split(".")

    fun moduleSubpath(modulePath: String): String {
        return buildString {
            var startDots = true
            modulePath.forEach { char ->
                when {
                    char == '.' && startDots -> append("../")
                    char == '.' -> append('/')
                    else -> {
                        startDots = false
                        append(char)
                    }
                }
            }
        }.trimEnd('/')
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
        val module = when {
            prefix.isEmpty() -> this
            startsWith(prefix) -> removePrefix(prefix)
            else -> return null
        }
        return module.childSegment()
    }

    private fun String.childSegment(): String? =
        when (val dotIndex = indexOf('.')) {
            in 1..Int.MAX_VALUE -> substring(0, dotIndex)
            -1 -> takeIf(String::isNotEmpty)
            else -> null
        }
}
