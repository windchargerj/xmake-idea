package io.xmake.project.language

import com.intellij.openapi.diagnostic.logger
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One runtime-extracted parameter signature: parameter count, names, and shape flags.
 *  Scope APIs (`set_kind` etc.) carry no runtime function entity, so they arrive via the
 *  docs-derived overlay instead of this map. */
@Serializable
data class XMakeApiParamSignature(
    @SerialName("nparams")
    val nparams: Int = 0,
    @SerialName("vararg")
    val isVararg: Boolean = false,
    val params: List<String> = emptyList(),
    @SerialName("cfunc")
    val cfunc: Boolean = false,
)

/** Parsed result of one [XMakeApiDumpExporter] run. */
data class XMakeApiDumpPayload(
    val xmakeVersion: String?,
    val apis: JsonObject,
    val runtimeApiRegistrations: JsonArray,
    val params: Map<String, XMakeApiParamSignature>,
)

/** Parses the output of the bundled `scripts/xmake-api-dump-v2.lua` runtime exporter.
 *  Replaces the dual listing/registration refresh: one `xmake lua <script>` run yields
 *  the full API table, runtime registrations, and parameter signatures with per-source
 *  pcall degradation (see docs/validation/completion-deep-dive.md §6.2). */
internal object XMakeApiDumpExporter {

    private const val LENGTH_PREFIX = "DUMP_V2_LEN "
    private val Log = logger<XMakeApiDumpExporter>()
    private val API_LIST_KEYS = listOf(
        "description_builtin_apis",
        "description_builtin_module_apis",
        "script_instance_apis",
        "script_extension_module_apis",
        "description_scope_apis",
        "script_builtin_apis",
        "script_builtin_module_apis",
    )

    /** Parses one dump run output: `DUMP_V2_LEN <n>`, a line break, the JSON as the next
     *  line, n bytes long. Diagnostics from `xmake lua` ride stdout too, so the JSON is read
     *  as that line alone and checked against n, not from what follows it. A project script
     *  that prints a line of our own framing comes first, so the frame read is the last one. */
    fun parseOutput(output: String): XMakeCatalogDecodeResult<String> {
        val prefixAt = output.lastIndexOf(LENGTH_PREFIX)
        if (prefixAt < 0) {
            return XMakeCatalogDecodeResult.Failure(XMakeCatalogRefreshFailureKind.PROCESS_OUTPUT)
        }
        val prefixLine = output.substring(prefixAt).lineSequence().first()
        val length = prefixLine.removePrefix(LENGTH_PREFIX).trim().toIntOrNull()
            ?: return XMakeCatalogDecodeResult.Failure(XMakeCatalogRefreshFailureKind.PROCESS_OUTPUT)
        val afterPrefix = output
            .substring(prefixAt + prefixLine.length)
            .trimStart('\r', '\n')
        val json = afterPrefix.lineSequence().first()
        val byteLength = json.toByteArray(Charsets.UTF_8).size
        if (byteLength != length) {
            Log.warn("Dump output truncated: expected $length bytes, got $byteLength")
            return XMakeCatalogDecodeResult.Failure(XMakeCatalogRefreshFailureKind.PROCESS_OUTPUT)
        }
        return XMakeCatalogDecodeResult.Success(json)
    }

    /** The names in the seven API lists of a dump. The lists are all or nothing: an xmake that
     *  cannot enumerate one of them names no API, so that no name is judged against half a
     *  catalog. A list that is there but is no array of strings is a broken dump. */
    private fun apiLists(apis: JsonObject?): XMakeCatalogDecodeResult<Map<String, List<String>>> {
        val listed = API_LIST_KEYS.associateWith { apis?.get(it) }
        if (listed.values.any { it != null && !it.isArrayOfStrings() }) {
            return XMakeCatalogDecodeResult.Failure(XMakeCatalogRefreshFailureKind.SCHEMA)
        }
        val missing = listed.filterValues { it == null }.keys
        if (missing.isNotEmpty()) {
            Log.info("Dump v2 names no API: xmake left out the lists $missing")
            return XMakeCatalogDecodeResult.Success(listed.mapValues { emptyList() })
        }
        return XMakeCatalogDecodeResult.Success(
            listed.mapValues { (_, values) -> (values as JsonArray).map { (it as JsonPrimitive).content } },
        )
    }

    private fun JsonElement.isArrayOfStrings(): Boolean =
        this is JsonArray && all { it is JsonPrimitive && it.isString }

    /** Whether the dump itself says that no source enumerated a list: both list routes failed.
     *  An xmake that could not read its own API lists answered nothing, and an empty answer is
     *  no answer. The lists being absent from `apis` is not enough: the description may simply
     *  name no API. */
    private fun namesNoList(root: JsonObject): Boolean {
        val sources = root["sources"] as? JsonObject ?: return false
        val listSources = listOf("official_apis_list", "raw_apis_list")
        val reported = listSources.mapNotNull { name ->
            (sources[name] as? JsonObject)?.get("ok")?.jsonBoolOrNull()
        }
        return reported.isNotEmpty() && reported.none { it }
    }

    /** The policies of one dump, each `{name, description, default}` as the module that owns
     *  them declares it. A `policies` of another shape is a broken dump. */
    private fun policiesOf(element: JsonElement): XMakeCatalogDecodeResult<XMakePolicies> {
        val broken = XMakeCatalogDecodeResult.Failure(XMakeCatalogRefreshFailureKind.SCHEMA)
        if (element !is JsonArray) {
            return broken
        }

        val policies = mutableListOf<XMakePolicy>()
        for (entry in element) {
            val policy = entry as? JsonObject ?: return broken
            val name = policy["name"] as? JsonPrimitive ?: return broken
            if (!name.isString) return broken
            val described = policy["description"]
            if (described != null && (described !is JsonPrimitive || !described.isString)) return broken
            policies += XMakePolicy(
                name = name.content,
                description = described?.content.orEmpty(),
                defaultValue = policy["default"]?.takeUnless { it is JsonNull },
            )
        }
        return XMakeCatalogDecodeResult.Success(policies)
    }

    /** Decodes one dump JSON payload. The shape of what is there is validated; unknown keys
     *  are tolerated so newer dump producers stay forward-compatible. */
    fun decodeXMakeApiDumpPayload(payload: String): XMakeCatalogDecodeResult<XMakeApis> {
        val root = when (val parsed = parseRootObject(payload)) {
            is XMakeCatalogDecodeResult.Failure -> return parsed
            is XMakeCatalogDecodeResult.Success -> parsed.value
        }
        if (namesNoList(root)) {
            return XMakeCatalogDecodeResult.Failure(XMakeCatalogRefreshFailureKind.PROCESS_OUTPUT)
        }
        val apis = root["apis"]
        if (apis != null && apis !is JsonObject) {
            return XMakeCatalogDecodeResult.Failure(XMakeCatalogRefreshFailureKind.SCHEMA)
        }
        val names = when (val lists = apiLists(root["apis"] as? JsonObject)) {
            is XMakeCatalogDecodeResult.Failure -> return lists
            is XMakeCatalogDecodeResult.Success -> lists.value
        }
        val callableExtensionApis = when (
            val listed = (root["apis"] as? JsonObject)?.get("script_callable_module_apis")
        ) {
            null -> emptyList()
            else -> if (listed.isArrayOfStrings()) {
                (listed as JsonArray).map { (it as JsonPrimitive).content }
            } else {
                return XMakeCatalogDecodeResult.Failure(XMakeCatalogRefreshFailureKind.SCHEMA)
            }
        }
        val policies = if ("policies" in root) {
            when (val listed = policiesOf(root.getValue("policies"))) {
                is XMakeCatalogDecodeResult.Failure -> return listed
                is XMakeCatalogDecodeResult.Success -> listed.value
            }
        } else {
            null
        }

        return XMakeCatalogDecodeResult.Success(
            XMakeApis(
                descriptionBuiltinApis = names.getValue("description_builtin_apis"),
                descriptionBuiltinModuleApis = names.getValue("description_builtin_module_apis"),
                scriptInstanceApis = names.getValue("script_instance_apis"),
                scriptExtensionModuleApis = names.getValue("script_extension_module_apis"),
                scriptCallableModuleApis = callableExtensionApis,
                descriptionScopeApis = names.getValue("description_scope_apis"),
                scriptBuiltinApis = names.getValue("script_builtin_apis"),
                scriptBuiltinModuleApis = names.getValue("script_builtin_module_apis"),
                runtimeApiRegistrations = registrationsOf(root),
                rootApiRegistrations = strings(root["root_api_registrations"]),
                sourcesOk = sourcesOkOf(root),
                signatures = signaturesOf(root),
                xmakeVersion = (root["xmake_version"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content,
                platforms = enumerationOf(root, "platforms"),
                archs = enumerationOf(root, "archs"),
                modes = enumerationOf(root, "modes"),
                toolchains = enumerationOf(root, "toolchains"),
                tools = enumerationOf(root, "tools"),
                builtinRules = strings(root["builtin_rules"]),
                apiValueChecks = valueChecksOf(root),
                runtimes = enumerationOf(root, "runtimes"),
                engineCapabilities = engineOf(root),
                installLayout = layoutOf(root),
                projectScopeKinds = strings(root["project_scope_kinds"]),
                projectDescriptionLoaded = root["project_description_loaded"]?.jsonBoolOrNull(),
                descriptionFiles = strings(root["description_files"]),
                policies = policies,
                errors = strings(root["errors"]),
            ),
        )
    }

    /** The dump's root object, naming schema 2. Anything older, newer or of another shape
     *  is a schema this build cannot read. */
    private fun parseRootObject(payload: String): XMakeCatalogDecodeResult<JsonObject> {
        val root = try {
            Json.parseToJsonElement(payload)
        } catch (_: Exception) {
            return XMakeCatalogDecodeResult.Failure(XMakeCatalogRefreshFailureKind.JSON_PARSE)
        }
        if (root !is JsonObject || root["schema_version"]?.jsonIntOrNull() != 2) {
            return XMakeCatalogDecodeResult.Failure(XMakeCatalogRefreshFailureKind.SCHEMA)
        }
        return XMakeCatalogDecodeResult.Success(root)
    }

    /** The runtime registrations; an entry of another shape is left out, named in the log. */
    private fun registrationsOf(root: JsonObject): List<XMakeRuntimeApiRegistration> =
        (root["runtime_api_registrations"] as? JsonArray ?: JsonArray(emptyList()))
            .mapIndexedNotNull { index, entry ->
                val decoded = entry as? JsonObject ?: run {
                    Log.warn("The dump's registration #$index is not an object and is left out")
                    return@mapIndexedNotNull null
                }
                try {
                    Json.decodeFromJsonElement(XMakeRuntimeApiRegistration.serializer(), decoded)
                } catch (broken: IllegalArgumentException) {
                    Log.warn("The dump's registration #$index is of an unreadable shape and is left out", broken)
                    null
                }
            }

    /** The runtime parameter signatures; an entry without a parameter count is left out. */
    private fun signaturesOf(root: JsonObject): Map<String, XMakeApiParamSignature> =
        (root["params"] as? JsonObject ?: JsonObject(emptyMap())).mapNotNull { (name, value) ->
            (value as? JsonObject)?.let { obj ->
                val nparams = obj["nparams"]?.jsonIntOrNull() ?: return@mapNotNull null
                name to XMakeApiParamSignature(
                    nparams = nparams,
                    isVararg = obj["vararg"]?.jsonBoolOrNull() ?: false,
                    params = (obj["params"] as? JsonArray ?: JsonArray(emptyList()))
                        .mapNotNull { (it as? JsonPrimitive)?.content },
                    cfunc = obj["cfunc"]?.jsonBoolOrNull() ?: false,
                )
            }
        }.toMap()

    /** The values xmake's own checkers accept; an entry without scope or api is left out. */
    private fun valueChecksOf(root: JsonObject): List<XMakeApiValueCheck> =
        (root["api_value_checks"] as? JsonArray ?: JsonArray(emptyList()))
            .mapNotNull { it as? JsonObject }
            .mapNotNull { check ->
                val scope = (check["scope"] as? JsonPrimitive)?.content ?: return@mapNotNull null
                val api = (check["api"] as? JsonPrimitive)?.content ?: return@mapNotNull null
                XMakeApiValueCheck(
                    scope = scope,
                    api = api,
                    values = strings(check["values"]),
                    windowsClValues = strings(check["windows_cl_values"]),
                )
            }

    /** What the compiler of the xmake in use accepts; absent when the engine did not answer. */
    private fun engineOf(root: JsonObject): XMakeEngineCapabilities? {
        val reported = root["engine_capabilities"] as? JsonObject ?: return null
        fun capability(name: String): Boolean = reported[name]?.jsonBoolOrNull() ?: false
        return XMakeEngineCapabilities(
            integerDivision = capability("integer_division"),
            bitwise = capability("bitwise"),
            gotoAndLabels = capability("goto_and_labels"),
            attributes = capability("attributes"),
            globalDeclarations = capability("global_declarations"),
            namedVararg = capability("named_vararg"),
            globalAsName = capability("global_as_name"),
        )
    }

    /** Where the xmake in use keeps its files; absent when it named no layout. */
    private fun layoutOf(root: JsonObject): XMakeInstallLayout? {
        val layout = root["install_layout"] as? JsonObject ?: return null
        return XMakeInstallLayout(
            programDirectory = layout.jsonStringOf("program_directory") ?: "",
            programFile = layout.jsonStringOf("program_file") ?: "",
            globalDirectory = layout.jsonStringOf("global_directory") ?: "",
            builtinIncludesDirectory = layout.jsonStringOf("builtin_includes_directory") ?: "",
            moduleDirectories = strings(layout["module_directories"]),
        )
    }

    /** Whether each dump source enumerated its data, as `name to ok`. */
    private fun sourcesOkOf(root: JsonObject): Map<String, Boolean> =
        (root["sources"] as? JsonObject)?.mapNotNull { (name, status) ->
            (status as? JsonObject)?.get("ok")?.jsonBoolOrNull()?.let { name to it }
        }?.toMap().orEmpty()

    private fun strings(element: JsonElement?): List<String> =
        (element as? JsonArray ?: JsonArray(emptyList())).mapNotNull { (it as? JsonPrimitive)?.content }

    private fun enumerationOf(root: JsonObject, key: String): List<String> =
        strings((root["value_enumerations"] as? JsonObject)?.get(key))

    private fun JsonElement.jsonIntOrNull(): Int? =
        (this as? JsonPrimitive)?.content?.toIntOrNull()

    private fun JsonElement.jsonBoolOrNull(): Boolean? =
        (this as? JsonPrimitive)?.content?.toBooleanStrictOrNull()

    private fun JsonObject.jsonStringOf(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
}
