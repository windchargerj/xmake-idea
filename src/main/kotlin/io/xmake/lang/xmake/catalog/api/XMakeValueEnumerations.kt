package io.xmake.lang.xmake.catalog.api

/** Value enumerations xmake owns as data, exported by the runtime: the
 *  vocabulary of `set_plat`, `set_arch`, the build modes (`mode.*` rules),
 *  toolchains, tool names, the runtimes the toolchains declare, the builtin rule names, and
 *  the values its own API checkers accept. */
data class XMakeValueEnumerations(
    val platforms: List<XMakeApiName> = emptyList(),
    val archs: List<XMakeApiName> = emptyList(),
    val modes: List<XMakeApiName> = emptyList(),
    val toolchains: List<XMakeApiName> = emptyList(),
    val tools: List<XMakeApiName> = emptyList(),
    val runtimes: List<XMakeApiName> = emptyList(),
    val builtinRules: List<XMakeApiName> = emptyList(),
    val checks: List<XMakeApiValueCheckFact> = emptyList(),
)

/** The string values xmake's own checker accepts for a scope property, the
 *  list `xmake check api` judges `set_<api>` against (xmake keeps them in
 *  `modules/private/check/checkers/api/<scope>/<api>.lua`). */
data class XMakeApiValueCheckFact(
    val scope: String,
    val api: String,
    val values: List<XMakeApiName> = emptyList(),
    /** Accepted only for a target on windows that builds with a cl tool. */
    val windowsClValues: List<XMakeApiName> = emptyList(),
)
