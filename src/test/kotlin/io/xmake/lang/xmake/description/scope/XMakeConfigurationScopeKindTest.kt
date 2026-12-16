package io.xmake.lang.xmake.description.scope

import java.util.Locale
import junit.framework.TestCase

class XMakeConfigurationScopeKindTest : TestCase() {

    fun testKeywordsAreTakenExactlyAsWritten() {
        val originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        try {
            val expectedKeywords = listOf(
                ConfigurationScopeKind.TARGET to "target",
                ConfigurationScopeKind.OPTION to "option",
                ConfigurationScopeKind.PACKAGE to "package",
                ConfigurationScopeKind.TASK to "task",
                ConfigurationScopeKind.RULE to "rule",
                ConfigurationScopeKind.TOOLCHAIN to "toolchain",
            )
            assertEquals(expectedKeywords.map { it.first }, ConfigurationScopeKind.builtins)
            for ((scopeKind, expectedKeyword) in expectedKeywords) {
                val keyword = scopeKind.toDescriptionKeyword()
                val endKeyword = scopeKind.toDescriptionEndKeyword()

                assertEquals(expectedKeyword, keyword)
                assertEquals("${expectedKeyword}_end", endKeyword)
                assertEquals(expectedKeyword, scopeKind.toDescriptionKeywordOrNull())
                assertEquals("${expectedKeyword}_end", scopeKind.toDescriptionEndKeywordOrNull())

                assertEquals(
                    DescriptionScopeCall.ConfigurationEntry(scopeKind),
                    DescriptionScopeCallClassifier.classify(keyword),
                )
                assertEquals(
                    DescriptionScopeCall.ConfigurationEnd(scopeKind),
                    DescriptionScopeCallClassifier.classify(endKeyword),
                )
                assertNull(DescriptionScopeCallClassifier.classify(keyword.uppercase(Locale.ROOT)))
                assertNull(DescriptionScopeCallClassifier.classify(keyword.replaceFirstChar { it.uppercase(Locale.ROOT) }))
            }
            assertNull(DescriptionScopeCallClassifier.classify("Target_end"))
            assertNull(DescriptionScopeCallClassifier.classify("Namespace_end"))
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    fun testCaseVariantsOfARuntimeKindClassifyToNothing() {
        val scopeKinds = listOf("xpack")

        assertNull(DescriptionScopeCallClassifier.classify("Xpack", scopeKinds))
        assertNull(DescriptionScopeCallClassifier.classify("XPACK", scopeKinds))
        assertNull(DescriptionScopeCallClassifier.classify("Xpack_end", scopeKinds))
        assertEquals(
            DescriptionScopeCall.ConfigurationEntry(ConfigurationScopeKind.Custom("xpack")),
            DescriptionScopeCallClassifier.classify("xpack", scopeKinds),
        )
    }

    fun testRuntimeKindIsTakenAsWritten() {
        assertEquals(
            ConfigurationScopeKind.Custom("xpack"),
            ConfigurationScopeKind.forScopeKind("xpack"),
        )
        assertEquals(
            ConfigurationScopeKind.Custom("Xpack"),
            ConfigurationScopeKind.forScopeKind("Xpack"),
        )
        assertEquals(ConfigurationScopeKind.TARGET, ConfigurationScopeKind.forScopeKind("target"))
        assertNull(ConfigurationScopeKind.forScopeKind("platform"))
        assertNull(ConfigurationScopeKind.forScopeKind(""))
    }

    fun testCustomScopeKindRoundTripsKeywordsAndUnknownReturnsNull() {
        val xpack = ConfigurationScopeKind.Custom("xpack")

        assertEquals("xpack", xpack.toDescriptionKeyword())
        assertEquals("xpack_end", xpack.toDescriptionEndKeyword())
        assertEquals("xpack", xpack.toDescriptionKeywordOrNull())
        assertEquals("xpack_end", xpack.toDescriptionEndKeywordOrNull())
        assertNull(ConfigurationScopeKind.UNKNOWN.toDescriptionKeywordOrNull())
        assertNull(ConfigurationScopeKind.UNKNOWN.toDescriptionEndKeywordOrNull())
    }
}
