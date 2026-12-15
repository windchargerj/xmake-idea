package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeParameterSignature
import io.xmake.project.language.XMakeApiDumpExporter
import io.xmake.project.language.XMakeCatalogDecodeResult
import io.xmake.project.language.toApiCatalog
import java.io.File

/** What the dump of a real xmake reflects about its functions, read the way the editor reads
 *  it. The recording keeps the reflection measured against the binary it came from, so that a
 *  change in the dump's shape or in what is kept of it shows here first. */
class XMakeReflectedParametersRecordingTest : XMakeTestCase() {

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

    /** An instance method drops its `self`; a name xmake only made up to take the argument
     *  (`path.join` reflects `p`) says nothing; a getter takes no parameter. */
    fun testTheSignaturesThatSaySomethingAreKeptAndTheOthersLeft() {
        val signatures = recorded.toApiCatalog().parameterSignatures
        fun reflected(key: String) = XMakeArgumentCatalog.reflectedParametersOf(
            requireNotNull(signatures[key]) { "no signature for $key" }
        )

        assertEquals(XMakeArgumentCatalog.ReflectedParameters(listOf("sourcefile", "opt"), takesTheRest = false), reflected("target:fileconfig"))
        assertEquals(XMakeArgumentCatalog.ReflectedParameters(listOf("filepath", "mode", "opt"), takesTheRest = false), reflected("io.open"))
        assertEquals(XMakeArgumentCatalog.ReflectedParameters(emptyList(), takesTheRest = false), reflected("target:name"))
        assertEquals(XMakeArgumentCatalog.ReflectedParameters(listOf("name"), takesTheRest = true), reflected("target:set"))
        assertNull("a name that only stands for the argument", XMakeArgumentCatalog.reflectedParametersOf(requireNotNull(signatures["path.join"])))

        assertEquals(549, signatures.keys.count { XMakeArgumentCatalog.reflectedParametersOf(requireNotNull(signatures[it])) != null })
    }
}
