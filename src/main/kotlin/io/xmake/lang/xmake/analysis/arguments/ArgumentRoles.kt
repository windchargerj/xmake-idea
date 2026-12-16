package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.xmake.description.scope.XMakeDeclaredNameArguments

/** The role of one argument, independent of where its candidate values come from. */
enum class ArgumentRole(val declarationKeyword: String? = null) {
    ENUM_VALUES,
    FILE_PATH,
    MODULE_PATH,
    POLICY_NAME,
    TARGET_NAME("target"),
    OPTION_NAME("option"),
    RULE_NAME("rule"),
    PACKAGE_NAME("package"),
    PLATFORM_NAME,
    ARCH_NAME,
    MODE_NAME,
    TOOLCHAIN_NAME,
    TOOL_NAME,
    BOOLEAN_VALUE,
    FUNCTION_VALUE,
    INSTANCE_PROPERTIES,
    NONE;

    val keywords: Set<String>
        get() = when (this) {
            BOOLEAN_VALUE -> setOf("true", "false")
            FUNCTION_VALUE -> setOf("function")
            else -> emptySet()
        }

    companion object {
        fun forDeclaration(entryKeyword: String): ArgumentRole? =
            entries.firstOrNull { it.declarationKeyword == entryKeyword }
    }
}

internal data class ArgumentExpectation(val role: ArgumentRole, val choices: EnumValues? = null)

/** Both set_arch(value) and target:set("arch", value) use the rule for arch. */
object ArgumentRoles {
    private class PropertyRule(vararg val roles: ArgumentRole, val variadic: Boolean = false) {
        fun roleAt(ordinal: Int): ArgumentRole {
            val index = if (variadic) ordinal.coerceAtMost(roles.lastIndex) else ordinal
            return roles.getOrNull(index) ?: ArgumentRole.NONE
        }
    }

    private val propertyRules = mapOf(
        // The docs list a single string, but xmake accepts multiple warning levels.
        "warnings" to PropertyRule(ArgumentRole.ENUM_VALUES, variadic = true),
        "toolset" to PropertyRule(ArgumentRole.NONE, ArgumentRole.TOOL_NAME),
        "plat" to PropertyRule(ArgumentRole.PLATFORM_NAME),
        "arch" to PropertyRule(ArgumentRole.ARCH_NAME),
        "toolchains" to PropertyRule(ArgumentRole.TOOLCHAIN_NAME, variadic = true),
        "allowedplats" to PropertyRule(ArgumentRole.PLATFORM_NAME, variadic = true),
        "allowedarchs" to PropertyRule(ArgumentRole.ARCH_NAME, variadic = true),
        "allowedmodes" to PropertyRule(ArgumentRole.MODE_NAME, variadic = true),
        "defaultplat" to PropertyRule(ArgumentRole.PLATFORM_NAME),
        "defaultarchs" to PropertyRule(ArgumentRole.ARCH_NAME, variadic = true),
        "defaultmode" to PropertyRule(ArgumentRole.MODE_NAME),
        "imports" to PropertyRule(ArgumentRole.MODULE_PATH, variadic = true),
        "policy" to PropertyRule(ArgumentRole.POLICY_NAME, ArgumentRole.NONE),
    )

    // Only the first argument of these root APIs has a predefined role.
    private val rootRoles = mapOf(
        "includes" to ArgumentRole.FILE_PATH,
        "import" to ArgumentRole.MODULE_PATH,
        "inherit" to ArgumentRole.MODULE_PATH,
        "is_plat" to ArgumentRole.PLATFORM_NAME,
        "is_arch" to ArgumentRole.ARCH_NAME,
        "is_mode" to ArgumentRole.MODE_NAME,
    )

    private val apiPrefixes = listOf("set_", "add_", "del_", "remove_", "on_", "before_", "after_")

    /** The enclosing scope determines which declarations add_deps can reference. */
    fun roleAt(calleeName: String, ordinal: Int, scopeName: String? = null): ArgumentRole {
        val entryKeyword = XMakeDeclaredNameArguments.entryKeywordOf(calleeName, scopeName)
        if (entryKeyword != null) {
            val isNameSlot = XMakeDeclaredNameArguments.isTopLevelNameAt(calleeName, ordinal) ||
                XMakeDeclaredNameArguments.isArrayNameAt(calleeName, ordinal)
            if (isNameSlot) return ArgumentRole.forDeclaration(entryKeyword) ?: ArgumentRole.NONE
        }
        val rule = propertyOf(calleeName)?.let(propertyRules::get)
        if (rule != null) return rule.roleAt(ordinal)
        return rootRoles[calleeName]?.takeIf { ordinal == 0 } ?: ArgumentRole.NONE
    }

    /** Resolve one API argument after translating instance properties and scope-table keys. */
    internal fun resolve(
        name: String,
        ordinal: Int,
        scopeName: String?,
        apiType: String?,
        runtime: RuntimeArguments?,
    ): ArgumentExpectation? {
        val registered = roleAt(name, ordinal, scopeName)
        when (registered) {
            ArgumentRole.ENUM_VALUES -> Unit
            ArgumentRole.NONE -> {
                if (apiType == "paths") return ArgumentExpectation(ArgumentRole.FILE_PATH)
                val keyword = ApiSignatures.documentedParameterAt(name, scopeName, ordinal)?.keywordRole
                if (keyword != null) return ArgumentExpectation(keyword)
            }
            else -> return ArgumentExpectation(registered)
        }

        val property = propertyOf(name)
        val checked = property?.let { runtime?.valuesFor(scopeName, it) }
        val documented = ApiSignatures.propertyValues(name, scopeName, ordinal, runtime?.xmakeVersion)
        val choices = if (checked != null) EnumValues(checked, documented?.parameter ?: property) else documented
        // A registered enum owns its slot even if this installation supplies no choices.
        if (choices == null && registered == ArgumentRole.NONE) return null
        return ArgumentExpectation(ArgumentRole.ENUM_VALUES, choices)
    }

    // Variadic properties document all their values under the first parameter.
    internal fun documentedIndex(property: String, ordinal: Int): Int =
        if (propertyRules[property]?.variadic == true) 0 else ordinal

    val properties: Set<String> get() = propertyRules.keys

    val rootApis: Set<String> get() = rootRoles.keys

    /** The scope property behind an API name (`set_kind` -> `kind`). */
    fun propertyOf(calleeName: String): String? =
        apiPrefixes.firstOrNull { calleeName.startsWith(it) }?.let { calleeName.removePrefix(it) }
}
