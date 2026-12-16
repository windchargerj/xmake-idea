package io.xmake.lang.xmake.description.scope

import junit.framework.TestCase

class DescriptionScopeCallClassifierTest : TestCase() {

    fun testClassifiesAllKnownDescriptionScopeCallsExactly() {
        val expectedCalls = linkedMapOf(
            "target" to DescriptionScopeCall.ConfigurationEntry(ConfigurationScopeKind.TARGET),
            "target_end" to DescriptionScopeCall.ConfigurationEnd(ConfigurationScopeKind.TARGET),
            "option" to DescriptionScopeCall.ConfigurationEntry(ConfigurationScopeKind.OPTION),
            "option_end" to DescriptionScopeCall.ConfigurationEnd(ConfigurationScopeKind.OPTION),
            "package" to DescriptionScopeCall.ConfigurationEntry(ConfigurationScopeKind.PACKAGE),
            "package_end" to DescriptionScopeCall.ConfigurationEnd(ConfigurationScopeKind.PACKAGE),
            "rule" to DescriptionScopeCall.ConfigurationEntry(ConfigurationScopeKind.RULE),
            "rule_end" to DescriptionScopeCall.ConfigurationEnd(ConfigurationScopeKind.RULE),
            "task" to DescriptionScopeCall.ConfigurationEntry(ConfigurationScopeKind.TASK),
            "task_end" to DescriptionScopeCall.ConfigurationEnd(ConfigurationScopeKind.TASK),
            "toolchain" to DescriptionScopeCall.ConfigurationEntry(ConfigurationScopeKind.TOOLCHAIN),
            "toolchain_end" to DescriptionScopeCall.ConfigurationEnd(ConfigurationScopeKind.TOOLCHAIN),
            "namespace" to DescriptionScopeCall.NamespaceEntry,
            "namespace_end" to DescriptionScopeCall.NamespaceEnd
        )

        assertEquals(14, expectedCalls.size)
        assertEquals(
            expectedCalls.filterValues {
                it is DescriptionScopeCall.NamespaceEntry ||
                    it is DescriptionScopeCall.ConfigurationEntry
            }.keys,
            DescriptionScopeCallClassifier.structuralEntryNames,
        )
        expectedCalls.forEach { (name, expected) ->
            assertEquals(name, expected, DescriptionScopeCallClassifier.classify(name))
        }
    }

    fun testRejectsCaseVariantsLookalikesAndUnregisteredCustomScopeNames() {
        listOf(
            "Target",
            "TARGET",
            "target_ends",
            "namespace_begin",
            "namespace.end",
            "custom",
            "custom_end",
            "after_build",
            ""
        ).forEach { name ->
            assertNull(name, DescriptionScopeCallClassifier.classify(name))
        }
    }

    fun testClassifiesRuntimeRegisteredScopeKindsAndRejectsUnmodelledOrCaseVariants() {
        val scopeKinds = listOf("target", "xpack", "xpack_component", "platform")

        assertEquals(
            DescriptionScopeCall.ConfigurationEntry(ConfigurationScopeKind.Custom("xpack")),
            DescriptionScopeCallClassifier.classify("xpack", scopeKinds),
        )
        assertEquals(
            DescriptionScopeCall.ConfigurationEnd(ConfigurationScopeKind.Custom("xpack")),
            DescriptionScopeCallClassifier.classify("xpack_end", scopeKinds),
        )
        assertEquals(
            DescriptionScopeCall.ConfigurationEntry(ConfigurationScopeKind.Custom("xpack_component")),
            DescriptionScopeCallClassifier.classify("xpack_component", scopeKinds),
        )
        assertTrue(DescriptionScopeCallClassifier.isStructuralEntry("xpack", scopeKinds))
        assertTrue(DescriptionScopeCallClassifier.isStructuralEnd("xpack_end", scopeKinds))
        assertTrue("xpack" in DescriptionScopeCallClassifier.structuralEntryNames(scopeKinds))
        assertNull(DescriptionScopeCallClassifier.classify("Xpack", scopeKinds))
        assertNull(DescriptionScopeCallClassifier.classify("platform", scopeKinds))
        assertNull(DescriptionScopeCallClassifier.classify("platform_end", scopeKinds))
    }
}
