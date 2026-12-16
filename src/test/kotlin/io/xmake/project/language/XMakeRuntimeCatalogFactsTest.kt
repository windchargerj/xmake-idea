package io.xmake.project.language

import io.xmake.lang.xmake.catalog.api.XMakeApiName
import io.xmake.lang.xmake.catalog.api.XMakeApiValueCheckFact
import io.xmake.lang.xmake.catalog.api.XMakeEngineCapabilitiesFact
import io.xmake.lang.xmake.catalog.api.XMakeInstallLayoutFact
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeParameterSignature
import io.xmake.lang.xmake.catalog.policy.XMakePolicyDefaultToken
import io.xmake.lang.xmake.catalog.policy.XMakePolicyValueSchema
import io.xmake.run.command.RemotePathMapper
import java.nio.file.Path
import junit.framework.TestCase
import kotlinx.serialization.json.JsonPrimitive

class XMakeRuntimeCatalogFactsTest : TestCase() {

    fun testSignatureAndValueChecksPreserveRuntimeDetails() {
        val dump = XMakeApis(
            signatures = mapOf(
                "target:set" to XMakeApiParamSignature(nparams = 2, isVararg = true, params = listOf("self", "key")),
            ),
            apiValueChecks = listOf(
                XMakeApiValueCheck("target", "optimize", values = listOf("fast"), windowsClValues = listOf("smallest")),
            ),
            engineCapabilities = XMakeEngineCapabilities(attributes = true, globalAsName = true),
            projectDescriptionLoaded = false,
            sourcesOk = mapOf("runtime_api_registrations" to false),
        )

        val catalog = dump.toApiCatalog()

        assertEquals(
            XMakeRuntimeParameterSignature(2, listOf("self", "key"), true),
            catalog.parameterSignatures["target:set"],
        )
        assertEquals(
            XMakeApiValueCheckFact(
                scope = "target",
                api = "optimize",
                values = listOf(XMakeApiName("fast")),
                windowsClValues = listOf(XMakeApiName("smallest")),
            ),
            catalog.valueEnumerations.checks.single(),
        )
        assertEquals(XMakeEngineCapabilitiesFact(attributes = true, globalAsName = true), catalog.environment.engine)
        assertEquals(false, catalog.environment.projectDescriptionLoaded)
        assertEquals(dump.sourcesOk, catalog.sourcesOk)
    }

    fun testPolicyDefaultsKeepJsonTypesAndMissingDefaultsRemainUnknown() {
        val policies = listOf(
            XMakePolicy("a", defaultValue = JsonPrimitive(true)),
            XMakePolicy("b", defaultValue = JsonPrimitive("true")),
            XMakePolicy("c"),
        )

        assertEquals(
            listOf(
                XMakePolicyValueSchema.Partial(XMakePolicyDefaultToken("true")),
                XMakePolicyValueSchema.Partial(XMakePolicyDefaultToken("\"true\"")),
                XMakePolicyValueSchema.Unknown,
            ),
            policies.toPolicyCatalog().definitions.map { it.valueSchema },
        )
    }

    fun testOnlyLocalPathsReachTheRuntimeEnvironment() {
        val dump = XMakeApis(
            installLayout = XMakeInstallLayout(
                programDirectory = "bin",
                programFile = "bad\u0000path",
                globalDirectory = "outside",
                builtinIncludesDirectory = " ",
                moduleDirectories = listOf("second", "outside", "first", "second"),
            ),
            descriptionFiles = listOf("", "xmake.lua", "bad\u0000path", "outside", "included.lua"),
        )
        val local = Path.of("local")
        val mapper = RemotePathMapper { path ->
            if (path == Path.of("outside")) null else local.resolve(path)
        }

        val environment = dump.withLocalPaths(mapper).toApiCatalog().environment

        assertEquals(
            XMakeInstallLayoutFact(
                programDirectory = local.resolve("bin").toString(),
                moduleDirectories = listOf("second", "first", "second").map { local.resolve(it).toString() },
            ),
            environment.installation,
        )
        assertEquals(
            listOf("xmake.lua", "included.lua").map { local.resolve(it).toString() },
            environment.descriptionFiles,
        )
        assertEquals("bin", dump.installLayout?.programDirectory)
    }
}
