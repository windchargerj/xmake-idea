package io.xmake.lang.xmake.description.scope

fun ConfigurationScopeKind.toDescriptionKeywordOrNull(): String? = when (this) {
    ConfigurationScopeKind.TARGET -> "target"
    ConfigurationScopeKind.OPTION -> "option"
    ConfigurationScopeKind.PACKAGE -> "package"
    ConfigurationScopeKind.TASK -> "task"
    ConfigurationScopeKind.RULE -> "rule"
    ConfigurationScopeKind.TOOLCHAIN -> "toolchain"
    is ConfigurationScopeKind.Custom -> keyword
    ConfigurationScopeKind.UNKNOWN -> null
}

fun ConfigurationScopeKind.toDescriptionKeyword(): String =
    toDescriptionKeywordOrNull() ?: error("UNKNOWN has no description keyword")

fun ConfigurationScopeKind.toDescriptionEndKeywordOrNull(): String? =
    toDescriptionKeywordOrNull()?.let { "${it}_end" }

fun ConfigurationScopeKind.toDescriptionEndKeyword(): String =
    "${toDescriptionKeyword()}_end"
