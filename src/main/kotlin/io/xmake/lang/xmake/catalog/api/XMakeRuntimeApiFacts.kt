package io.xmake.lang.xmake.catalog.api


/** Raw parameter names include the receiver (`self`) and any placeholders reported by the runtime. */
data class XMakeRuntimeParameterSignature(
    val parameterCount: Int,
    val names: List<String>,
    val takesTheRest: Boolean = false,
)

/** API name exactly as exported, including whitespace and separators. */
@JvmInline
value class XMakeApiName(val value: String) {
    override fun toString(): String = value
}

/** Preserves export order and duplicates until [XMakeApiCatalog] canonicalizes the data. */
class XMakeRuntimeApiFacts(
    descriptionBuiltinApis: List<XMakeApiName> = emptyList(),
    descriptionBuiltinModuleApis: List<XMakeApiName> = emptyList(),
    descriptionScopeApis: List<XMakeApiName> = emptyList(),
    scriptBuiltinApis: List<XMakeApiName> = emptyList(),
    scriptBuiltinModuleApis: List<XMakeApiName> = emptyList(),
    scriptExtensionModuleApis: List<XMakeApiName> = emptyList(),
    scriptCallableModuleApis: List<XMakeApiName> = emptyList(),
    scriptInstanceApis: List<XMakeApiName> = emptyList(),
    runtimeApiRegistrations: List<XMakeRuntimeApiRegistrationFact> = emptyList(),
    rootApiRegistrations: List<String> = emptyList(),
    sourcesOk: Map<String, Boolean> = emptyMap(),
    valueEnumerations: XMakeValueEnumerations = XMakeValueEnumerations(),
    environment: XMakeRuntimeEnvironment = XMakeRuntimeEnvironment(),
    parameterSignatures: Map<String, XMakeRuntimeParameterSignature> = emptyMap(),
) {
    private val snapshot = XMakeRuntimeApiFactSnapshot(
        descriptionBuiltinApis = descriptionBuiltinApis.immutableCopy(),
        descriptionBuiltinModuleApis = descriptionBuiltinModuleApis.immutableCopy(),
        descriptionScopeApis = descriptionScopeApis.immutableCopy(),
        scriptBuiltinApis = scriptBuiltinApis.immutableCopy(),
        scriptBuiltinModuleApis = scriptBuiltinModuleApis.immutableCopy(),
        scriptExtensionModuleApis = scriptExtensionModuleApis.immutableCopy(),
        scriptCallableModuleApis = scriptCallableModuleApis.immutableCopy(),
        scriptInstanceApis = scriptInstanceApis.immutableCopy(),
        runtimeApiRegistrations = runtimeApiRegistrations.immutableCopy(),
        rootApiRegistrations = rootApiRegistrations.immutableCopy(),
        sourcesOk = buildMap { putAll(sourcesOk) },
        valueEnumerations = valueEnumerations.immutableCopy(),
        environment = environment.copy(
            installation = environment.installation?.let { layout ->
                layout.copy(moduleDirectories = layout.moduleDirectories.immutableCopy())
            },
            projectScopeKinds = environment.projectScopeKinds.immutableCopy(),
            descriptionFiles = environment.descriptionFiles.immutableCopy(),
        ),
        parameterSignatures = buildMap(parameterSignatures.size) {
            for ((name, signature) in parameterSignatures) {
                put(name, signature.copy(names = signature.names.immutableCopy()))
            }
        },
    )

    val descriptionBuiltinApis: List<XMakeApiName>
        get() = snapshot.descriptionBuiltinApis

    val descriptionBuiltinModuleApis: List<XMakeApiName>
        get() = snapshot.descriptionBuiltinModuleApis

    val descriptionScopeApis: List<XMakeApiName>
        get() = snapshot.descriptionScopeApis

    val scriptBuiltinApis: List<XMakeApiName>
        get() = snapshot.scriptBuiltinApis

    val scriptBuiltinModuleApis: List<XMakeApiName>
        get() = snapshot.scriptBuiltinModuleApis

    val scriptExtensionModuleApis: List<XMakeApiName>
        get() = snapshot.scriptExtensionModuleApis

    val scriptCallableModuleApis: List<XMakeApiName>
        get() = snapshot.scriptCallableModuleApis

    val scriptInstanceApis: List<XMakeApiName>
        get() = snapshot.scriptInstanceApis

    val runtimeApiRegistrations: List<XMakeRuntimeApiRegistrationFact>
        get() = snapshot.runtimeApiRegistrations

    val rootApiRegistrations: List<String>
        get() = snapshot.rootApiRegistrations

    val sourcesOk: Map<String, Boolean>
        get() = snapshot.sourcesOk

    val valueEnumerations: XMakeValueEnumerations
        get() = snapshot.valueEnumerations

    val environment: XMakeRuntimeEnvironment
        get() = snapshot.environment

    val parameterSignatures: Map<String, XMakeRuntimeParameterSignature>
        get() = snapshot.parameterSignatures

    override fun equals(other: Any?): Boolean =
        other is XMakeRuntimeApiFacts && snapshot == other.snapshot

    override fun hashCode(): Int = snapshot.hashCode()
}

// Freeze caller-owned collections once. Order and repeated entries matter in the raw facts.
private fun <T> List<T>.immutableCopy(): List<T> = buildList(size) { addAll(this@immutableCopy) }

private fun XMakeValueEnumerations.immutableCopy(): XMakeValueEnumerations = copy(
    platforms = platforms.immutableCopy(),
    archs = archs.immutableCopy(),
    modes = modes.immutableCopy(),
    toolchains = toolchains.immutableCopy(),
    tools = tools.immutableCopy(),
    runtimes = runtimes.immutableCopy(),
    builtinRules = builtinRules.immutableCopy(),
    checks = buildList(checks.size) {
        for (check in checks) {
            add(check.copy(values = check.values.immutableCopy(), windowsClValues = check.windowsClValues.immutableCopy()))
        }
    },
)

private data class XMakeRuntimeApiFactSnapshot(
    val descriptionBuiltinApis: List<XMakeApiName>,
    val descriptionBuiltinModuleApis: List<XMakeApiName>,
    val descriptionScopeApis: List<XMakeApiName>,
    val scriptBuiltinApis: List<XMakeApiName>,
    val scriptBuiltinModuleApis: List<XMakeApiName>,
    val scriptExtensionModuleApis: List<XMakeApiName>,
    val scriptCallableModuleApis: List<XMakeApiName>,
    val scriptInstanceApis: List<XMakeApiName>,
    val runtimeApiRegistrations: List<XMakeRuntimeApiRegistrationFact>,
    val rootApiRegistrations: List<String>,
    val sourcesOk: Map<String, Boolean>,
    val valueEnumerations: XMakeValueEnumerations,
    val environment: XMakeRuntimeEnvironment,
    val parameterSignatures: Map<String, XMakeRuntimeParameterSignature>,
)

data class XMakeRuntimeApiRegistrationFact(
    val name: XMakeApiName,
    val provider: String,
    val apiType: String,
)

/** Environment reported by the project's Xmake runtime. */
data class XMakeRuntimeEnvironment(
    val xmakeVersion: String? = null,
    val engine: XMakeEngineCapabilitiesFact? = null,
    val installation: XMakeInstallLayoutFact? = null,
    /** Builtin scopes plus those registered by includes, such as `includes("@builtin/xpack")`. */
    val projectScopeKinds: List<String> = emptyList(),
    /** Null if unreported. A failed load leaves only builtin scopes. */
    val projectDescriptionLoaded: Boolean? = null,
    /** Resolved paths of the root xmake.lua and its includes. Empty if the root failed to load. */
    val descriptionFiles: List<String> = emptyList(),
)

/** Each flag records the result of compiling a Lua syntax probe. */
data class XMakeEngineCapabilitiesFact(
    val integerDivision: Boolean = false,
    val bitwise: Boolean = false,
    val gotoAndLabels: Boolean = false,
    val attributes: Boolean = false,
    val globalDeclarations: Boolean = false,
    val namedVararg: Boolean = false,
    /** Whether `global` is still a regular name there, so that a declaration starts only before
     *  `<`, a name, `*` or `function` (Lua 5.5's parser under LUA_COMPAT_GLOBAL). */
    val globalAsName: Boolean = false,
)

data class XMakeInstallLayoutFact(
    val programDirectory: String = "",
    val programFile: String = "",
    val globalDirectory: String = "",
    val builtinIncludesDirectory: String = "",
    val moduleDirectories: List<String> = emptyList(),
)
