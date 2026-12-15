package io.xmake.lang.xmake.script.instances

import junit.framework.TestCase

class InstanceTypeTest : TestCase() {

    fun testValueAndToStringPreserveExactCaseSensitiveText() {
        val instanceType = InstanceType(" Target ")

        assertEquals(" Target ", instanceType.value)
        assertEquals(instanceType.value, instanceType.toString())
        assertFalse(instanceType == InstanceType(" target "))
    }

    fun testBlankRejectionIsAPluginLocalDefensiveInvariant() {
        listOf("", " ", "\t\r\n").forEach { value ->
            try {
                InstanceType(value)
                fail("Expected blank instance type to be rejected")
            } catch (_: IllegalArgumentException) {
                // This is a local representation invariant, not an official Xmake naming rule.
            }
        }
    }
}
