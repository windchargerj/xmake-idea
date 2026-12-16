package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeExperimentalSettings

/** Parameter hints tolerate unknown versions. Inserted values require a compatible runtime. */
class DocumentedSignaturesTest : XMakeTestCase() {

    // JUnit builds the test before setUp() starts the IDE; the service exists only then.
    private lateinit var settings: XMakeExperimentalSettings

    override fun setUp() {
        super.setUp()
        settings = XMakeExperimentalSettings.getInstance()
    }

    override fun tearDown() {
        try {
            settings.loadState(XMakeExperimentalSettings.State())
        } finally {
            super.tearDown()
        }
    }

    fun testParameterHintsAllowUnknownVersions() {
        assertTrue(DocumentedSignatures.allowed(DocumentedSignatures.Fact.PARAMETER, null))
        assertEquals(listOf("kind"), ApiSignatures.parameters("set_kind", null, null)?.map { it.name })
    }

    fun testValuesAndOptionsRequireTheSnapshotVersionOrNewer() {
        val baseline = requireNotNull(DocumentedSignatures.baselineVersion) { "the snapshot names no version" }

        assertTrue(DocumentedSignatures.allowed(DocumentedSignatures.Fact.VALUE, baseline))
        assertNotNull(ApiSignatures.documentedValues("set_kind", "target", 0, baseline))
        assertTrue(DocumentedSignatures.optionsFor("add_requires", null, baseline).isNotEmpty())

        val olderVersions = listOf(null, "3.0.0", "2.9.9", "unknown")
        for (version in olderVersions) {
            assertFalse("version $version", DocumentedSignatures.allowed(DocumentedSignatures.Fact.VALUE, version))
            assertNull("version $version", ApiSignatures.documentedValues("set_kind", "target", 0, version))
            assertTrue("version $version", DocumentedSignatures.optionsFor("add_requires", null, version).isEmpty())
        }
    }

    fun testPropertyAliasesAndVariadicArgumentsReuseDocumentedValues() {
        val version = requireNotNull(DocumentedSignatures.baselineVersion)
        val languages = requireNotNull(ApiSignatures.documentedValues("set_languages", "target", 0, version))
        assertEquals(languages, ApiSignatures.propertyValues("add_languages", "target", 0, version))

        val warnings = requireNotNull(ApiSignatures.documentedValues("set_warnings", "target", 0, version))
        assertEquals(warnings, ApiSignatures.propertyValues("set_warnings", "target", 2, version))
        assertNull(ApiSignatures.propertyValues("set_warnings", "target", 2, null))
    }

    fun testDisablingDocumentedCallsSuppressesHintsValuesAndOptions() {
        settings.documentedCalls(false)

        assertFalse(DocumentedSignatures.allowed(DocumentedSignatures.Fact.PARAMETER, null))
        assertFalse(DocumentedSignatures.allowed(DocumentedSignatures.Fact.VALUE, DocumentedSignatures.baselineVersion))
        assertNull(ApiSignatures.parameters("set_kind", null, null))
        assertNull(ApiSignatures.documentedValues("set_kind", "target", 0, DocumentedSignatures.baselineVersion))
        assertTrue(DocumentedSignatures.optionsFor("add_requires", null, DocumentedSignatures.baselineVersion).isEmpty())
    }
}
