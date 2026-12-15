package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation
import junit.framework.TestCase

class ImportScanRootTest : TestCase() {

    fun testProjectsTheRangeOfItsLocation() {
        val location = SemanticLocation(
            fileIdentity = FileIdentity("xmake.lua"),
            offset = 4,
            rangeStartOffset = 2,
            rangeEndOffset = 6,
        )
        val root = ImportScanRoot(
            id = "2:6:script",
            location = location,
        )

        assertSame(location, root.location)
        assertEquals(2, root.rangeStartOffset)
        assertEquals(6, root.rangeEndOffset)
        assertFalse(root.isFileRoot)
    }

    fun testAFileRootKnowsItIsOne() {
        val root = ImportScanRoot(
            id = "0:9:file",
            location = SemanticLocation(FileIdentity("xmake.lua"), 0, 0, 9),
            isFileRoot = true,
        )

        assertTrue(root.isFileRoot)
    }

    fun testWithoutARangeTheRootHasNoOffsets() {
        val root = ImportScanRoot(
            id = "file",
            location = SemanticLocation(
                fileIdentity = FileIdentity("xmake.lua"),
                offset = 0,
            ),
        )

        assertNull(root.rangeStartOffset)
        assertNull(root.rangeEndOffset)
    }

    fun testRejectsBlankIdentity() {
        try {
            ImportScanRoot(
                id = " ",
                location = SemanticLocation(
                    fileIdentity = FileIdentity("xmake.lua"),
                    offset = 0,
                ),
            )
            fail("blank import scan root identity must be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected invariant failure.
        }
    }
}
