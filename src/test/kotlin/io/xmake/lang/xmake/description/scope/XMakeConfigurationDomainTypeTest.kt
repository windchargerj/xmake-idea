package io.xmake.lang.xmake.description.scope

import java.util.Locale
import junit.framework.TestCase

class XMakeConfigurationDomainTypeTest : TestCase() {

    fun testKeywordsAreTakenExactlyAsWritten() {
        val originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        try {
            val expectedKeywords = listOf(
                ConfigurationDomainType.TARGET to "target",
                ConfigurationDomainType.OPTION to "option",
                ConfigurationDomainType.PACKAGE to "package",
                ConfigurationDomainType.TASK to "task",
                ConfigurationDomainType.RULE to "rule",
                ConfigurationDomainType.TOOLCHAIN to "toolchain",
            )
            assertEquals(expectedKeywords.map { it.first }, ConfigurationDomainType.builtins)
            for ((type, expectedKeyword) in expectedKeywords) {
                val keyword = type.toDescriptionKeyword()
                val endKeyword = type.toDescriptionEndKeyword()

                assertEquals(expectedKeyword, keyword)
                assertEquals("${expectedKeyword}_end", endKeyword)
                assertEquals(expectedKeyword, type.toDescriptionKeywordOrNull())
                assertEquals("${expectedKeyword}_end", type.toDescriptionEndKeywordOrNull())

                assertEquals(
                    DescriptionScopeCall.ConfigurationEntry(type),
                    DescriptionScopeCallClassifier.classify(keyword),
                )
                assertEquals(
                    DescriptionScopeCall.ConfigurationEnd(type),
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
            DescriptionScopeCall.ConfigurationEntry(ConfigurationDomainType.Custom("xpack")),
            DescriptionScopeCallClassifier.classify("xpack", scopeKinds),
        )
    }

    fun testRuntimeKindIsTakenAsWritten() {
        assertEquals(
            ConfigurationDomainType.Custom("xpack"),
            ConfigurationDomainType.forScopeKind("xpack"),
        )
        assertEquals(
            ConfigurationDomainType.Custom("Xpack"),
            ConfigurationDomainType.forScopeKind("Xpack"),
        )
        assertEquals(ConfigurationDomainType.TARGET, ConfigurationDomainType.forScopeKind("target"))
        assertNull(ConfigurationDomainType.forScopeKind("platform"))
        assertNull(ConfigurationDomainType.forScopeKind(""))
    }

    fun testCustomDomainTypeRoundTripsKeywordsAndUnknownReturnsNull() {
        val xpack = ConfigurationDomainType.Custom("xpack")

        assertEquals("xpack", xpack.toDescriptionKeyword())
        assertEquals("xpack_end", xpack.toDescriptionEndKeyword())
        assertEquals("xpack", xpack.toDescriptionKeywordOrNull())
        assertEquals("xpack_end", xpack.toDescriptionEndKeywordOrNull())
        assertNull(ConfigurationDomainType.UNKNOWN.toDescriptionKeywordOrNull())
        assertNull(ConfigurationDomainType.UNKNOWN.toDescriptionEndKeywordOrNull())
    }
}
