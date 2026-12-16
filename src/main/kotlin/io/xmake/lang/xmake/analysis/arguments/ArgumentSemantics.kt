package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.xmake.description.scope.XMakeDeclaredNameArguments


/** What completions mean inside one string argument of an API call. */
enum class ArgumentSemantic {
    /** The values xmake names for the argument: the ones its own checker accepts for the property
     *  the API sets (`set_kind`), else the ones xmake-docs lists for the parameter. */
    ENUM_VALUES,

    /** Relative file path (includes-style sibling resolution). */
    FILE_PATH,

    /** Dotted module path (import/inherit/imports). */
    MODULE_PATH,

    /** Policy name from the runtime policy catalog. */
    POLICY_NAME,

    /** Target names the project declares (`target("x")`). */
    TARGET_NAME,

    /** Option names the project declares. */
    OPTION_NAME,

    /** Rule names: the rules the project declares plus xmake's builtin rules. */
    RULE_NAME,

    /** Package names the project declares. */
    PACKAGE_NAME,

    /** Platform names xmake knows (`windows`, `linux`, ...). */
    PLATFORM_NAME,

    /** Architecture names xmake knows (`x86_64`, `arm64`, ...). */
    ARCH_NAME,

    /** Build mode names (the `mode.*` builtin rules: `debug`, `release`, ...). */
    MODE_NAME,

    /** Toolchain names xmake ships (`clang`, `gcc`, `msvc`, ...). */
    TOOLCHAIN_NAME,

    /** Tool names xmake ships (`gcc`, `cl`, `clang`, ...). */
    TOOL_NAME,

    /** A boolean, where xmake-docs types the argument as one (`set_showmenu(true)`, `optional = true`). */
    BOOLEAN_VALUE,

    /** A callback, where xmake-docs types the argument as one (`on_load(function (target) end)`). */
    FUNCTION_VALUE,

    /** Property names of the enclosing instance (`target:set("<caret>")`). */
    INSTANCE_PROPERTIES,

    /** Nothing meaningful to complete for this argument. */
    NONE,
    ;

    /** The Lua keywords an argument of this meaning is written as: `true` and `false` for a
     *  boolean, `function` for a callback. */
    val keywords: Set<String>
        get() = when (this) {
            BOOLEAN_VALUE -> setOf("true", "false")
            FUNCTION_VALUE -> setOf("function")
            else -> emptySet()
        }

    /** The keyword whose declarations an argument with this meaning names, `target` for a target
     *  name; null when the argument names nothing the project declares. */
    val declaredBy: String?
        get() = when (this) {
            TARGET_NAME -> "target"
            OPTION_NAME -> "option"
            RULE_NAME -> "rule"
            PACKAGE_NAME -> "package"
            else -> null
        }

    companion object {
        /** The meaning of an argument that names what [entryKeyword] declares. */
        fun naming(entryKeyword: String): ArgumentSemantic? = entries.firstOrNull { it.declaredBy == entryKeyword }
    }
}

/** Argument positions xmake names no value set for, keyed the way xmake itself models the
 *  DSL: `set_arch("x86_64")` and `target:set("arch", "x86_64")` are one mechanism (the
 *  interpreter writes scope properties), so the table is keyed by property name after the
 *  `set_/add_/on_/...` prefix, not by API name. A property xmake names the values of is in
 *  the table only where the table adds what xmake-docs leaves out. */
object ArgumentSemanticRegistry {

    /** Per-ordinal semantics of a property's API; a non-variadic tail is NONE,
     *  a variadic tail repeats the last entry. */
    private val propertySemantics: Map<String, List<ArgumentSemantic>> = mapOf(
        // xmake takes several warning levels (`modules/core/tools/cl.lua`, `nf_warnings`);
        // xmake-docs types the parameter `string`.
        "warnings" to listOf(ArgumentSemantic.ENUM_VALUES),
        "toolset" to listOf(ArgumentSemantic.NONE, ArgumentSemantic.TOOL_NAME),
        // vocabularies xmake owns
        "plat" to listOf(ArgumentSemantic.PLATFORM_NAME),
        "arch" to listOf(ArgumentSemantic.ARCH_NAME),
        "toolchains" to listOf(ArgumentSemantic.TOOLCHAIN_NAME),
        "allowedplats" to listOf(ArgumentSemantic.PLATFORM_NAME),
        "allowedarchs" to listOf(ArgumentSemantic.ARCH_NAME),
        "allowedmodes" to listOf(ArgumentSemantic.MODE_NAME),
        "defaultplat" to listOf(ArgumentSemantic.PLATFORM_NAME),
        "defaultarchs" to listOf(ArgumentSemantic.ARCH_NAME),
        "defaultmode" to listOf(ArgumentSemantic.MODE_NAME),
        // dotted module paths
        "imports" to listOf(ArgumentSemantic.MODULE_PATH),
        // policy catalog (set_policy: name, value)
        "policy" to listOf(ArgumentSemantic.POLICY_NAME, ArgumentSemantic.NONE),
    )

    /** Root (scope-less) APIs; the interpreter registers them outside every scope. */
    private val rootSemantics: Map<String, List<ArgumentSemantic>> = mapOf(
        "includes" to listOf(ArgumentSemantic.FILE_PATH),
        "import" to listOf(ArgumentSemantic.MODULE_PATH),
        "inherit" to listOf(ArgumentSemantic.MODULE_PATH),
        "is_plat" to listOf(ArgumentSemantic.PLATFORM_NAME),
        "is_arch" to listOf(ArgumentSemantic.ARCH_NAME),
        "is_mode" to listOf(ArgumentSemantic.MODE_NAME),
    )

    private val apiPrefixes = listOf("set_", "add_", "del_", "remove_", "on_", "before_", "after_")

    /** The properties of the table xmake takes several values of. */
    private val variadicProperties: Set<String> = setOf(
        "warnings", "imports", "toolchains", "allowedplats", "allowedarchs", "allowedmodes", "defaultarchs",
    )

    /** What the [ordinal]th argument of [calleeName] is inside the scope [scopeName] names:
     *  the arguments of `add_deps` name what that scope declares, the others are read from the
     *  tables. NONE where the slot rule says the API names no name there, such as the
     *  configuration table of `add_requireconfs`. */
    fun semanticsFor(calleeName: String, ordinal: Int, scopeName: String? = null): ArgumentSemantic {
        val entryKeyword = XMakeDeclaredNameArguments.entryKeywordOf(calleeName, scopeName)
        val isNameSlot = XMakeDeclaredNameArguments.isTopLevelNameAt(calleeName, ordinal) ||
            XMakeDeclaredNameArguments.isArrayNameAt(calleeName, ordinal)
        if (entryKeyword != null && isNameSlot) {
            return ArgumentSemantic.naming(entryKeyword) ?: ArgumentSemantic.NONE
        }
        val semantics = semanticsOf(calleeName) ?: return ArgumentSemantic.NONE
        if (semantics.isEmpty()) return ArgumentSemantic.NONE
        val index = if (isVariadic(calleeName)) {
            ordinal.coerceAtMost(semantics.size - 1)
        } else {
            ordinal
        }
        return semantics.getOrElse(index) { ArgumentSemantic.NONE }
    }

    /** The values xmake-docs lists for the argument at [ordinal] of [calleeName] in [scopeName]:
     *  read from the API's own entry, else from the `set_` or `add_` API of the property it
     *  writes (`add_languages` shares those of `set_languages`), the way xmake's own checkers
     *  are keyed by the property. A property the table knows to take several values lists
     *  them for its one parameter. */
    internal fun documentedValuesOf(
        calleeName: String,
        scopeName: String?,
        ordinal: Int,
        installedVersion: String?,
    ): XMakeDocumentedValues? {
        val apis = propertyOf(calleeName)?.let { property -> listOf(calleeName, "set_$property", "add_$property") }
            ?: listOf(calleeName)
        val index = if (isVariadic(calleeName)) 0 else ordinal
        return apis.firstNotNullOfOrNull { api -> XMakeApiSignatures.documentedValues(api, scopeName, index, installedVersion) }
    }

    /** Every scope property the table describes (`arch`, `policy`, ...). */
    fun properties(): Set<String> = propertySemantics.keys

    /** Every root API the table describes (`includes`, `import`, ...). */
    fun rootApis(): Set<String> = rootSemantics.keys

    /** The scope property behind an API name (`set_kind` -> `kind`). */
    fun propertyOf(calleeName: String): String? =
        apiPrefixes.firstOrNull { calleeName.startsWith(it) }?.let { calleeName.removePrefix(it) }

    private fun semanticsOf(calleeName: String): List<ArgumentSemantic>? =
        propertyOf(calleeName)?.let(propertySemantics::get) ?: rootSemantics[calleeName]

    private fun isVariadic(calleeName: String): Boolean =
        propertyOf(calleeName) in variadicProperties
}
