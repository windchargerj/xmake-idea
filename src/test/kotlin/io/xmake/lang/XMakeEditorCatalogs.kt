package io.xmake.lang

import io.xmake.lang.xmake.analysis.arguments.DocumentedSignatures
import io.xmake.lang.xmake.catalog.api.XMakeApiCatalog
import io.xmake.lang.xmake.catalog.api.XMakeInstallLayoutFact
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeApiFacts
import io.xmake.lang.xmake.catalog.policy.XMakePolicyCatalog
import io.xmake.lang.xmake.catalog.policy.XMakePolicyDefinition
import io.xmake.lang.xmake.catalog.policy.XMakePolicyName
import io.xmake.lang.xmake.catalog.policy.XMakePolicyValueSchema
import io.xmake.lang.xmake.catalog.policy.XMakeRuntimePolicyFacts
import io.xmake.project.language.XMakeApis
import java.io.File

/** The recorded dump predates the editor's version and project load information. */
internal fun editorApis(): XMakeApis {
    val apis = XMakeTestData.apis()
    return apis.copy(
        xmakeVersion = DocumentedSignatures.baselineVersion,
        projectDescriptionLoaded = apis.projectDescriptionLoaded ?: true,
    )
}

internal val defaultPolicyCatalog by lazy {
    val definitions = XMakeTestData.policies().map { policy ->
        XMakePolicyDefinition(
            name = XMakePolicyName(policy.name),
            description = policy.description,
            valueSchema = XMakePolicyValueSchema.Unknown,
        )
    }
    XMakePolicyCatalog.from(XMakeRuntimePolicyFacts(definitions))
}

/** Copy the actual published snapshot, including changes made directly on the fake source. */
internal fun XMakeApiCatalog.withInstallation(programDirectory: File): XMakeApiCatalog {
    val installation = XMakeInstallLayoutFact(
        programDirectory = programDirectory.path,
        moduleDirectories = listOf("modules", "core/sandbox/modules/import").map { programDirectory.resolve(it).path },
    )
    return XMakeApiCatalog.from(
        XMakeRuntimeApiFacts(
            descriptionBuiltinApis = descriptionBuiltinApis,
            descriptionBuiltinModuleApis = descriptionBuiltinModuleApis,
            descriptionScopeApis = descriptionScopeApis,
            scriptBuiltinApis = scriptBuiltinApis,
            scriptBuiltinModuleApis = scriptBuiltinModuleApis,
            scriptExtensionModuleApis = scriptExtensionModuleApis,
            scriptCallableModuleApis = scriptCallableModuleApis,
            scriptInstanceApis = scriptInstanceApis,
            runtimeApiRegistrations = runtimeApiRegistrations,
            rootApiRegistrations = rootApiRegistrations,
            sourcesOk = sourcesOk,
            parameterSignatures = parameterSignatures,
            valueEnumerations = valueEnumerations,
            environment = environment.copy(installation = installation),
        ),
    )
}
