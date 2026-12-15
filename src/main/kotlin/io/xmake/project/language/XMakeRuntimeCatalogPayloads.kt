package io.xmake.project.language

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** The typed payload of one dump run, as `scripts/xmake-api-dump-v2.lua` prints it. */
@Serializable
data class XMakeApis(
    @SerialName("description_builtin_apis")
    val descriptionBuiltinApis: Apis = emptyList(),
    @SerialName("description_builtin_module_apis")
    val descriptionBuiltinModuleApis: Apis = emptyList(),
    @SerialName("script_instance_apis")
    val scriptInstanceApis: Apis = emptyList(),
    @SerialName("script_extension_module_apis")
    val scriptExtensionModuleApis: Apis = emptyList(),
    /** Extension modules whose export is callable itself, named by module path. */
    @SerialName("script_callable_module_apis")
    val scriptCallableModuleApis: Apis = emptyList(),
    @SerialName("description_scope_apis")
    val descriptionScopeApis: Apis = emptyList(),
    @SerialName("script_builtin_apis")
    val scriptBuiltinApis: Apis = emptyList(),
    @SerialName("script_builtin_module_apis")
    val scriptBuiltinModuleApis: Apis = emptyList(),
    @SerialName("runtime_api_registrations")
    val runtimeApiRegistrations: List<XMakeRuntimeApiRegistration> = emptyList(),
    /** The interpreter's root registry (`_ROOTAPIS`) as the xmake in use reports it; empty
     *  for a dump that could not read it, which keeps the source-verified fallbacks. */
    @SerialName("root_api_registrations")
    val rootApiRegistrations: List<String> = emptyList(),
    /** Whether each dump source enumerated its data. Absent in older dumps, so a missing
     *  entry means "unknown", not "failed". */
    val sourcesOk: Map<String, Boolean> = emptyMap(),
    /** Runtime-extracted parameter signatures (dump v2). */
    val signatures: Map<String, XMakeApiParamSignature> = emptyMap(),
    val xmakeVersion: String? = null,
    /** Value enumerations xmake owns as data (dump v2). */
    val platforms: List<String> = emptyList(),
    val archs: List<String> = emptyList(),
    val modes: List<String> = emptyList(),
    val toolchains: List<String> = emptyList(),
    val tools: List<String> = emptyList(),
    @SerialName("builtin_rules")
    val builtinRules: List<String> = emptyList(),
    /** The values xmake's own API checkers accept (dump v2). */
    @SerialName("api_value_checks")
    val apiValueChecks: List<XMakeApiValueCheck> = emptyList(),
    /** The runtimes the toolchains declare, each a `set_runtimes` in a toolchain's `xmake.lua`. */
    val runtimes: List<String> = emptyList(),
    /** What the compiler of the xmake in use accepts (dump v2); null when the engine did not answer. */
    @SerialName("engine_capabilities")
    val engineCapabilities: XMakeEngineCapabilities? = null,
    /** Where the xmake in use keeps its files, as that xmake reports them (dump v2). */
    @SerialName("install_layout")
    val installLayout: XMakeInstallLayout? = null,
    /** The scope kinds the project's interpreter defines, the ones includes register among them. */
    @SerialName("project_scope_kinds")
    val projectScopeKinds: List<String> = emptyList(),
    /** Whether the project's description loaded in that interpreter; null when the dump could not
     *  tell. A description that failed to load leaves the kinds at the interpreter's built-ins. */
    @SerialName("project_description_loaded")
    val projectDescriptionLoaded: Boolean? = null,
    /** The files xmake loaded as the project's description, the root xmake.lua and every one an
     *  includes reached, each the path the build host spells; empty when the root did not load. */
    @SerialName("description_files")
    val descriptionFiles: List<String> = emptyList(),
    /** The policies xmake defines; null when the xmake in use named none, so that no policy name
     *  is judged against a list that is not its own. */
    val policies: XMakePolicies? = null,
    /** What the dump recorded as failed, each `source: message`. The answer is served as it
     *  is, and the settings page names what is missing from it. */
    val errors: List<String> = emptyList(),
)

typealias Apis = List<String>

/** What the compiler of the xmake in use accepts: each field is one line the dump had the
 *  engine compile. Together they tell the Lua dialect without a version number, which xmake
 *  does not expose. */
@Serializable
data class XMakeEngineCapabilities(
    @SerialName("integer_division")
    val integerDivision: Boolean = false,
    val bitwise: Boolean = false,
    @SerialName("goto_and_labels")
    val gotoAndLabels: Boolean = false,
    val attributes: Boolean = false,
    @SerialName("global_declarations")
    val globalDeclarations: Boolean = false,
    @SerialName("named_vararg")
    val namedVararg: Boolean = false,
    /** Whether `global` is still a regular name, the usual build of Lua 5.5 (LUA_COMPAT_GLOBAL). */
    @SerialName("global_as_name")
    val globalAsName: Boolean = false,
)

/** The directories of the xmake in use, each the answer of that xmake: `os.programdir()`,
 *  `os.programfile()`, `global.directory()`, and the directories `import` searches. */
@Serializable
data class XMakeInstallLayout(
    @SerialName("program_directory")
    val programDirectory: String = "",
    @SerialName("program_file")
    val programFile: String = "",
    @SerialName("global_directory")
    val globalDirectory: String = "",
    @SerialName("builtin_includes_directory")
    val builtinIncludesDirectory: String = "",
    @SerialName("module_directories")
    val moduleDirectories: List<String> = emptyList(),
)

/** The string values xmake's own checker accepts for one scope API, the list
 *  `xmake check api` judges `set_<api>` against. */
@Serializable
data class XMakeApiValueCheck(
    val scope: String,
    val api: String,
    val values: List<String> = emptyList(),
    @SerialName("windows_cl_values")
    val windowsClValues: List<String> = emptyList(),
)

@Serializable
data class XMakeRuntimeApiRegistration(
    val name: String,
    val provider: String,
    @SerialName("api_type")
    val apiType: String,
)

@Serializable
data class XMakePolicy(
    val name: String,
    val description: String = "",
    @SerialName("default")
    val defaultValue: JsonElement? = null
)

typealias XMakePolicies = List<XMakePolicy>
