package io.xmake.lang.xmake.catalog.api

/** What the running xmake reflects about the parameters of one of its functions: how many it
 *  takes, what it calls them, whether the last takes the rest. An instance method names its
 *  instance `self` first. A name xmake only made up to take the argument (`p`, `t`) is still a
 *  name here; whether it says anything is for the consumer to decide. */
data class XMakeRuntimeParameterSignature(
    val parameterCount: Int,
    val names: List<String>,
    val takesTheRest: Boolean = false,
)

/**
 * Exact API name exported by the selected Xmake runtime.
 *
 * This carrier does not parse, trim, validate, or assign semantic meaning to
 * the exported text. Source readiness and payload validation are separate
 * catalog concerns.
 */
@JvmInline
value class XMakeApiName(val value: String) {
    override fun toString(): String = value
}

/**
 * Raw API facts grouped by the seven families exported by Xmake.
 *
 * Occurrence order and duplicates are retained. This value does not express
 * readiness, availability, contextual lookup, or module/member structure.
 */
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
        descriptionBuiltinApis = descriptionBuiltinApis.toList(),
        descriptionBuiltinModuleApis = descriptionBuiltinModuleApis.toList(),
        descriptionScopeApis = descriptionScopeApis.toList(),
        scriptBuiltinApis = scriptBuiltinApis.toList(),
        scriptBuiltinModuleApis = scriptBuiltinModuleApis.toList(),
        scriptExtensionModuleApis = scriptExtensionModuleApis.toList(),
        scriptCallableModuleApis = scriptCallableModuleApis.toList(),
        scriptInstanceApis = scriptInstanceApis.toList(),
        runtimeApiRegistrations = runtimeApiRegistrations.toList(),
        rootApiRegistrations = rootApiRegistrations.toList(),
        sourcesOk = sourcesOk,
        valueEnumerations = valueEnumerations,
        environment = environment,
        parameterSignatures = parameterSignatures,
    )

    val descriptionBuiltinApis: List<XMakeApiName>
        get() = snapshot.descriptionBuiltinApis.toList()

    val descriptionBuiltinModuleApis: List<XMakeApiName>
        get() = snapshot.descriptionBuiltinModuleApis.toList()

    val descriptionScopeApis: List<XMakeApiName>
        get() = snapshot.descriptionScopeApis.toList()

    val scriptBuiltinApis: List<XMakeApiName>
        get() = snapshot.scriptBuiltinApis.toList()

    val scriptBuiltinModuleApis: List<XMakeApiName>
        get() = snapshot.scriptBuiltinModuleApis.toList()

    val scriptExtensionModuleApis: List<XMakeApiName>
        get() = snapshot.scriptExtensionModuleApis.toList()

    val scriptCallableModuleApis: List<XMakeApiName>
        get() = snapshot.scriptCallableModuleApis.toList()

    val scriptInstanceApis: List<XMakeApiName>
        get() = snapshot.scriptInstanceApis.toList()

    val runtimeApiRegistrations: List<XMakeRuntimeApiRegistrationFact>
        get() = snapshot.runtimeApiRegistrations.toList()

    val rootApiRegistrations: List<String>
        get() = snapshot.rootApiRegistrations.toList()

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

/** The xmake a project uses and the engine it runs on, each the answer of that xmake. */
data class XMakeRuntimeEnvironment(
    val xmakeVersion: String? = null,
    val engine: XMakeEngineCapabilitiesFact? = null,
    val installation: XMakeInstallLayoutFact? = null,
    /** The scope kinds the project's interpreter defines, those of the description DSL and the
     *  ones an include registers, `xpack` through `includes("@builtin/xpack")`. */
    val projectScopeKinds: List<String> = emptyList(),
    /** Whether the project's description loaded in the xmake that listed the kinds; null when it
     *  did not say. The kinds of a description that failed to load are the built-ins alone. */
    val projectDescriptionLoaded: Boolean? = null,
    /** The files xmake loaded as the project's description, the root `xmake.lua` and every one an
     *  `includes` reached, spelled as this machine sees them; the ones it cannot place are left
     *  out. Empty when the root did not load. What the kinds say of the project depends on them. */
    val descriptionFiles: List<String> = emptyList(),
)

/** What the compiler of the xmake in use accepts; each field is one line it compiled. */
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

/** The directories of the xmake in use, as it reports them. */
data class XMakeInstallLayoutFact(
    val programDirectory: String = "",
    val programFile: String = "",
    val globalDirectory: String = "",
    val builtinIncludesDirectory: String = "",
    val moduleDirectories: List<String> = emptyList(),
)
