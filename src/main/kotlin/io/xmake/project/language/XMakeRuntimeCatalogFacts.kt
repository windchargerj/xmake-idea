package io.xmake.project.language

import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeApiName
import io.xmake.lang.xmake.catalog.api.XMakeApiValueCheckFact
import io.xmake.lang.xmake.catalog.api.XMakeEngineCapabilitiesFact
import io.xmake.lang.xmake.catalog.api.XMakeInstallLayoutFact
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiFacts
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiRegistrationFact
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeEnvironment
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeParameterSignature
import io.xmake.lang.xmake.catalog.api.XMakeValueEnumerations
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog
import io.xmake.lang.xmake.catalog.policy.XMakePolicyDefaultToken
import io.xmake.lang.xmake.catalog.policy.XMakePolicyDefinition
import io.xmake.lang.xmake.catalog.policy.XMakePolicyName
import io.xmake.lang.xmake.catalog.policy.XMakePolicyValueSchema
import io.xmake.lang.xmake.catalog.policy.XMakeRuntimePolicyFacts

internal fun XMakeApis.toApiCatalog(): XMakeApiCatalog =
    XMakeApiCatalog.from(
        XMakeRuntimeApiFacts(
            descriptionBuiltinApis = descriptionBuiltinApis.map(::XMakeApiName),
            descriptionBuiltinModuleApis = descriptionBuiltinModuleApis.map(::XMakeApiName),
            descriptionScopeApis = descriptionScopeApis.map(::XMakeApiName),
            scriptBuiltinApis = scriptBuiltinApis.map(::XMakeApiName),
            scriptBuiltinModuleApis = scriptBuiltinModuleApis.map(::XMakeApiName),
            scriptExtensionModuleApis = scriptExtensionModuleApis.map(::XMakeApiName),
            scriptCallableModuleApis = scriptCallableModuleApis.map(::XMakeApiName),
            scriptInstanceApis = scriptInstanceApis.map(::XMakeApiName),
            runtimeApiRegistrations = runtimeApiRegistrations.map { registration ->
                XMakeRuntimeApiRegistrationFact(
                    name = XMakeApiName(registration.name),
                    provider = registration.provider,
                    apiType = registration.apiType,
                )
            },
            rootApiRegistrations = rootApiRegistrations,
            sourcesOk = sourcesOk,
            valueEnumerations = toValueEnumerations(),
            environment = toRuntimeEnvironment(),
            parameterSignatures = signatures.mapValues { (_, signature) ->
                XMakeRuntimeParameterSignature(
                    parameterCount = signature.nparams,
                    names = signature.params,
                    takesTheRest = signature.isVararg,
                )
            },
        ),
    )

private fun XMakeApis.toValueEnumerations(): XMakeValueEnumerations = XMakeValueEnumerations(
    platforms = platforms.map(::XMakeApiName),
    archs = archs.map(::XMakeApiName),
    modes = modes.map(::XMakeApiName),
    toolchains = toolchains.map(::XMakeApiName),
    tools = tools.map(::XMakeApiName),
    builtinRules = builtinRules.map(::XMakeApiName),
    runtimes = runtimes.map(::XMakeApiName),
    checks = apiValueChecks.map { check ->
        XMakeApiValueCheckFact(
            scope = check.scope,
            api = check.api,
            values = check.values.map(::XMakeApiName),
            windowsClValues = check.windowsClValues.map(::XMakeApiName),
        )
    },
)

private fun XMakeApis.toRuntimeEnvironment(): XMakeRuntimeEnvironment = XMakeRuntimeEnvironment(
    xmakeVersion = xmakeVersion,
    engine = engineCapabilities?.let { engine ->
        XMakeEngineCapabilitiesFact(
            integerDivision = engine.integerDivision,
            bitwise = engine.bitwise,
            gotoAndLabels = engine.gotoAndLabels,
            attributes = engine.attributes,
            globalDeclarations = engine.globalDeclarations,
            namedVararg = engine.namedVararg,
            globalAsName = engine.globalAsName,
        )
    },
    installation = installLayout?.let { layout ->
        XMakeInstallLayoutFact(
            programDirectory = layout.programDirectory,
            programFile = layout.programFile,
            globalDirectory = layout.globalDirectory,
            builtinIncludesDirectory = layout.builtinIncludesDirectory,
            moduleDirectories = layout.moduleDirectories,
        )
    },
    projectScopeKinds = projectScopeKinds,
    projectDescriptionLoaded = projectDescriptionLoaded,
    descriptionFiles = descriptionFiles,
)

internal fun XMakePolicies.toPolicyCatalog(): XMakePolicyCatalog =
    XMakePolicyCatalog.from(XMakeRuntimePolicyFacts(map(XMakePolicy::toDefinition)))

private fun XMakePolicy.toDefinition(): XMakePolicyDefinition = XMakePolicyDefinition(
    name = XMakePolicyName(name),
    description = description,
    valueSchema = defaultValue?.let { XMakePolicyValueSchema.Partial(XMakePolicyDefaultToken(it.toString())) }
        ?: XMakePolicyValueSchema.Unknown,
)
