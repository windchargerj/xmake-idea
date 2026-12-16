package io.xmake.lang.xmake.catalog.api


/**
 * Canonical runtime API catalog payload.
 *
 * Canonicalization is a local cache/equality contract: identical occurrences
 * are collapsed and exact names are sorted inside each export family. It does
 * not assign Xmake availability, module/member, or contextual semantics.
 */
class XMakeApiCatalog private constructor(private val facts: XMakeRuntimeApiFacts) {

    val descriptionBuiltinApis: List<XMakeApiName>
        get() = facts.descriptionBuiltinApis

    val descriptionBuiltinModuleApis: List<XMakeApiName>
        get() = facts.descriptionBuiltinModuleApis

    val descriptionScopeApis: List<XMakeApiName>
        get() = facts.descriptionScopeApis

    val scriptBuiltinApis: List<XMakeApiName>
        get() = facts.scriptBuiltinApis

    val scriptBuiltinModuleApis: List<XMakeApiName>
        get() = facts.scriptBuiltinModuleApis

    val scriptExtensionModuleApis: List<XMakeApiName>
        get() = facts.scriptExtensionModuleApis

    val scriptCallableModuleApis: List<XMakeApiName>
        get() = facts.scriptCallableModuleApis

    val scriptInstanceApis: List<XMakeApiName>
        get() = facts.scriptInstanceApis

    val runtimeApiRegistrations: List<XMakeRuntimeApiRegistrationFact>
        get() = facts.runtimeApiRegistrations

    /** Empty means the dump could not verify the interpreter's root registry. */
    val rootApiRegistrations: List<String>
        get() = facts.rootApiRegistrations

    /** Whether each dump source enumerated its data; a missing entry means "unknown". */
    val sourcesOk: Map<String, Boolean>
        get() = facts.sourcesOk

    val parameterSignatures: Map<String, XMakeRuntimeParameterSignature>
        get() = facts.parameterSignatures

    val valueEnumerations: XMakeValueEnumerations
        get() = facts.valueEnumerations
    val environment: XMakeRuntimeEnvironment
        get() = facts.environment

    /** Whether any export family names an API. A dump that names none delivered nothing. */
    val knowsAnyApi: Boolean = sequenceOf(
            facts.descriptionBuiltinApis,
            facts.descriptionBuiltinModuleApis,
            facts.descriptionScopeApis,
            facts.scriptBuiltinApis,
            facts.scriptBuiltinModuleApis,
            facts.scriptExtensionModuleApis,
            facts.scriptCallableModuleApis,
            facts.scriptInstanceApis,
        ).any { it.isNotEmpty() }

    override fun equals(other: Any?): Boolean =
        other is XMakeApiCatalog && facts == other.facts

    override fun hashCode(): Int = facts.hashCode()

    companion object {
        fun from(facts: XMakeRuntimeApiFacts): XMakeApiCatalog = XMakeApiCatalog(
            XMakeRuntimeApiFacts(
                descriptionBuiltinApis = canonicalNames(facts.descriptionBuiltinApis),
                descriptionBuiltinModuleApis = canonicalNames(facts.descriptionBuiltinModuleApis),
                descriptionScopeApis = canonicalNames(facts.descriptionScopeApis),
                scriptBuiltinApis = canonicalNames(facts.scriptBuiltinApis),
                scriptBuiltinModuleApis = canonicalNames(facts.scriptBuiltinModuleApis),
                scriptExtensionModuleApis = canonicalNames(facts.scriptExtensionModuleApis),
                scriptCallableModuleApis = canonicalNames(facts.scriptCallableModuleApis),
                scriptInstanceApis = canonicalNames(facts.scriptInstanceApis),
                runtimeApiRegistrations = canonicalRegistrations(facts.runtimeApiRegistrations),
                rootApiRegistrations = facts.rootApiRegistrations.distinct().sorted(),
                sourcesOk = facts.sourcesOk,
                parameterSignatures = facts.parameterSignatures,
                valueEnumerations = canonicalEnumerations(facts.valueEnumerations),
                environment = canonicalEnvironment(facts.environment),
            ),
        )
    }
}

private fun canonicalNames(names: List<XMakeApiName>): List<XMakeApiName> =
    names.distinct().sortedBy(XMakeApiName::value)

private fun canonicalEnumerations(values: XMakeValueEnumerations): XMakeValueEnumerations =
    XMakeValueEnumerations(
        platforms = canonicalNames(values.platforms),
        archs = canonicalNames(values.archs),
        modes = canonicalNames(values.modes),
        toolchains = canonicalNames(values.toolchains),
        tools = canonicalNames(values.tools),
        runtimes = canonicalNames(values.runtimes),
        builtinRules = canonicalNames(values.builtinRules),
        checks = values.checks
            .distinct()
            .sortedWith(compareBy(XMakeApiValueCheckFact::scope, XMakeApiValueCheckFact::api))
            .map { check ->
                check.copy(values = canonicalNames(check.values), windowsClValues = canonicalNames(check.windowsClValues))
            },
    )

private fun canonicalEnvironment(environment: XMakeRuntimeEnvironment): XMakeRuntimeEnvironment =
    environment.copy(projectScopeKinds = environment.projectScopeKinds.distinct().sorted())

/**
 * Language loaders disagree on whether these APIs accept paths or values.
 * Xmake keeps the last registration, so omit the unstable type when comparing catalogs.
 */
private val APIS_WITH_UNSTABLE_TYPES = setOf("option.add_includedirs", "toolchain.add_linkdirs")

private fun canonicalRegistrations(
    registrations: List<XMakeRuntimeApiRegistrationFact>,
): List<XMakeRuntimeApiRegistrationFact> =
    registrations
        .map { registration ->
            if (registration.name.value in APIS_WITH_UNSTABLE_TYPES) registration.copy(apiType = "") else registration
        }
        .distinct()
        .sortedWith(compareBy({ it.name.value }, { it.provider }, { it.apiType }))
