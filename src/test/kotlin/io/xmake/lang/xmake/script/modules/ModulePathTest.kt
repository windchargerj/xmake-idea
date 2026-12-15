package io.xmake.lang.xmake.script.modules

import junit.framework.TestCase

class ModulePathTest : TestCase() {

    fun testValueAndToStringPreserveExactCaseSensitiveText() {
        val path = ModulePath("Core.Base.JSON")

        assertEquals("Core.Base.JSON", path.value)
        assertEquals(path.value, path.toString())
        assertFalse(path == ModulePath("core.base.json"))
    }

    fun testPreservesRelativeAndUnresolvedSegmentShapesWithoutNormalization() {
        assertEquals("..utils", ModulePath("..utils").value)
        assertEquals("core..base", ModulePath("core..base").value)
        assertEquals("core.", ModulePath("core.").value)
    }

    fun testBlankRejectionIsAPluginLocalDefensiveInvariant() {
        listOf("", " ", "\t\r\n").forEach { value ->
            try {
                ModulePath(value)
                fail("Expected blank module path to be rejected")
            } catch (_: IllegalArgumentException) {
                // This does not claim an official Xmake module-name validity rule.
            }
        }
    }
}
