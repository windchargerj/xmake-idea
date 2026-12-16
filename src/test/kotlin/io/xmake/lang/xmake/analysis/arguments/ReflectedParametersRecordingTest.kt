package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeParameterSignature
import io.xmake.project.language.XMakeApiDumpExporter
import io.xmake.project.language.XMakeCatalogDecodeResult
import io.xmake.project.language.toApiCatalog
import java.io.File

/** Decode the recorded runtime dump through the same path as the editor. */
class ReflectedParametersRecordingTest : XMakeTestCase() {

    private val recorded by lazy {
        val payload = File(testDataPath, "xmake_api_dump_v2_v3_1_2.json").readText()
        (XMakeApiDumpExporter.decodeXMakeApiDumpPayload(payload) as XMakeCatalogDecodeResult.Success).value
    }

    fun testTheRecordingCarriesWhatTheBinaryReflects() {
        assertEquals("3.1.2+HEAD.5d21e9daf", recorded.xmakeVersion)
        assertTrue("the dump of a whole xmake records no failed source", recorded.errors.isEmpty())
        assertEquals(574, recorded.signatures.size)
        assertEquals(
            XMakeRuntimeParameterSignature(3, listOf("self", "sourcefile", "opt")),
            recorded.toApiCatalog().parameterSignatures["target:fileconfig"],
        )
        assertEquals(
            XMakeRuntimeParameterSignature(2, listOf("self", "name"), takesTheRest = true),
            recorded.toApiCatalog().parameterSignatures["target:set"],
        )
    }

    fun testReflectionDropsSelfAndRejectsPlaceholderNames() {
        val signatures = recorded.toApiCatalog().parameterSignatures
        fun reflected(key: String) = ArgumentCatalog.reflectedParametersOf(
            requireNotNull(signatures[key]) { "no signature for $key" }
        )

        assertEquals(ArgumentCatalog.ReflectedParameters(listOf("sourcefile", "opt"), takesTheRest = false), reflected("target:fileconfig"))
        assertEquals(ArgumentCatalog.ReflectedParameters(listOf("filepath", "mode", "opt"), takesTheRest = false), reflected("io.open"))
        assertEquals(ArgumentCatalog.ReflectedParameters(emptyList(), takesTheRest = false), reflected("target:name"))
        assertEquals(ArgumentCatalog.ReflectedParameters(listOf("name"), takesTheRest = true), reflected("target:set"))
        assertNull("a name that only stands for the argument", ArgumentCatalog.reflectedParametersOf(requireNotNull(signatures["path.join"])))

        assertEquals(549, signatures.keys.count { ArgumentCatalog.reflectedParametersOf(requireNotNull(signatures[it])) != null })
    }
}
