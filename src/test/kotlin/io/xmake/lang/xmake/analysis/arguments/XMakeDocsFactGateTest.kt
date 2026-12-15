package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeExperimentalSettings

/** What a fact from xmake-docs may answer for the xmake in use. A parameter's name is a hint the
 *  reader weighs, so the switch for the documented calls alone decides it. A documented value,
 *  or the key of a trailing table, is written into the script, so it is offered only to an xmake
 *  at least as new as the snapshot: a documentation ahead of the binary must not put a value
 *  into a script that the binary rejects. A version that cannot be read counts as older. */
class XMakeDocsFactGateTest : XMakeTestCase() {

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

    fun testAParameterNameAnswersWhereverTheVersionIsUnknown() {
        assertTrue(XMakeDocsSignatures.allowed(XMakeDocsSignatures.Fact.PARAMETER, null))
        assertEquals(listOf("kind"), XMakeApiSignatures.parameters("set_kind", null, null)?.map { it.name })
    }

    fun testADocumentedValueNeedsAnXmakeAtLeastAsNewAsTheSnapshot() {
        val baseline = requireNotNull(XMakeDocsSignatures.baselineVersion) { "the snapshot names no version" }

        assertTrue(XMakeDocsSignatures.allowed(XMakeDocsSignatures.Fact.VALUE, baseline))
        assertNotNull(XMakeApiSignatures.documentedValues("set_kind", "target", 0, baseline))
        assertTrue(XMakeDocsSignatures.optionsFor("add_requires", null, baseline).isNotEmpty())

        val olderVersions = listOf(null, "3.0.0", "2.9.9", "unknown")
        for (version in olderVersions) {
            assertFalse("version $version", XMakeDocsSignatures.allowed(XMakeDocsSignatures.Fact.VALUE, version))
            assertNull("version $version", XMakeApiSignatures.documentedValues("set_kind", "target", 0, version))
            assertTrue("version $version", XMakeDocsSignatures.optionsFor("add_requires", null, version).isEmpty())
        }
    }

    fun testSwitchedOffNothingFromTheDocumentationAnswers() {
        settings.documentedCalls(false)

        assertFalse(XMakeDocsSignatures.allowed(XMakeDocsSignatures.Fact.PARAMETER, null))
        assertFalse(XMakeDocsSignatures.allowed(XMakeDocsSignatures.Fact.VALUE, XMakeDocsSignatures.baselineVersion))
        assertNull(XMakeApiSignatures.parameters("set_kind", null, null))
        assertNull(XMakeApiSignatures.documentedValues("set_kind", "target", 0, XMakeDocsSignatures.baselineVersion))
        assertTrue(XMakeDocsSignatures.optionsFor("add_requires", null, XMakeDocsSignatures.baselineVersion).isEmpty())
    }
}
