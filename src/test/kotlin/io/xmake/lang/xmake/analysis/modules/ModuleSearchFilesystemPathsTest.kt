package io.xmake.lang.xmake.analysis.modules

import junit.framework.TestCase

class ModuleSearchFilesystemPathsTest : TestCase() {

    fun testNormalizePathUsesForwardSlashes() {
        val normalized = ModuleSearchFilesystemPaths.normalizePath("C:\\Users\\windc\\..\\Projects")

        assertFalse(normalized.contains('\\'))
        assertTrue(normalized.endsWith("/Projects"))
    }

    fun testPathOfNormalizesJoinedPath() {
        val joined = ModuleSearchFilesystemPaths.pathOf("C:\\Users\\windc", "..\\Projects")

        assertFalse(joined.contains('\\'))
        assertTrue(joined.endsWith("/Projects"))
    }
}
