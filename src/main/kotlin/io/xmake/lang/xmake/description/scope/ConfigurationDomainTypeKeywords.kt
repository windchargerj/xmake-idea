package io.xmake.lang.xmake.description.scope

fun ConfigurationDomainType.toDescriptionKeywordOrNull(): String? = when (this) {
    ConfigurationDomainType.TARGET -> "target"
    ConfigurationDomainType.OPTION -> "option"
    ConfigurationDomainType.PACKAGE -> "package"
    ConfigurationDomainType.TASK -> "task"
    ConfigurationDomainType.RULE -> "rule"
    ConfigurationDomainType.TOOLCHAIN -> "toolchain"
    is ConfigurationDomainType.Custom -> keyword
    ConfigurationDomainType.UNKNOWN -> null
}

fun ConfigurationDomainType.toDescriptionKeyword(): String =
    toDescriptionKeywordOrNull() ?: error("UNKNOWN has no description keyword")

fun ConfigurationDomainType.toDescriptionEndKeywordOrNull(): String? =
    toDescriptionKeywordOrNull()?.let { "${it}_end" }

fun ConfigurationDomainType.toDescriptionEndKeyword(): String =
    "${toDescriptionKeyword()}_end"
