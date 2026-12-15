package io.xmake.lang.xmake.language.source

import junit.framework.TestCase

class SemanticLocationTest : TestCase() {

    fun testLocationStoresFileOffsetAndRange() {
        val location = SemanticLocation(
            fileIdentity = FileIdentity("src/xmake.lua"),
            offset = 12,
            rangeStartOffset = 10,
            rangeEndOffset = 14
        )

        assertEquals("src/xmake.lua", location.fileIdentity.value)
        assertEquals(12, location.offset)
        assertEquals(10, location.rangeStartOffset)
        assertEquals(14, location.rangeEndOffset)
    }

    fun testLocationEqualityUsesStableValues() {
        val first = SemanticLocation(FileIdentity("src/xmake.lua"), 12, 10, 14)
        val second = SemanticLocation(FileIdentity("src/xmake.lua"), 12, 10, 14)

        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
    }

    fun testLocationRejectsInvalidOffsetsAndRanges() {
        assertFails { SemanticLocation(FileIdentity("src/xmake.lua"), -1) }
        assertFails { SemanticLocation(FileIdentity("src/xmake.lua"), 5, rangeStartOffset = 6, rangeEndOffset = 7) }
        assertFails { SemanticLocation(FileIdentity("src/xmake.lua"), 5, rangeStartOffset = 3, rangeEndOffset = 2) }
        assertFails { SemanticLocation(FileIdentity("src/xmake.lua"), 5, rangeStartOffset = 3) }
        assertFails { SemanticLocation(FileIdentity("src/xmake.lua"), 5, rangeEndOffset = 8) }
    }

    fun testTextSpanRejectsInvalidRanges() {
        assertFails { TextSpan(startOffset = -1, endOffset = 0) }
        assertFails { TextSpan(startOffset = 5, endOffset = 4) }
    }

    fun testTextSpanUsesHalfOpenRangeForNonEmptySpans() {
        val span = TextSpan(startOffset = 5, endOffset = 8)

        assertEquals(3, span.length)
        assertFalse(span.contains(4))
        assertTrue(span.contains(5))
        assertTrue(span.contains(7))
        assertFalse(span.contains(8))
    }

    fun testTextSpanZeroLengthSpanContainsOnlyStartOffset() {
        val span = TextSpan(startOffset = 5, endOffset = 5)

        assertEquals(0, span.length)
        assertFalse(span.contains(4))
        assertTrue(span.contains(5))
        assertFalse(span.contains(6))
    }

    fun testTextSpanEndingAtTheFileEndHoldsThatEnd() {
        val span = TextSpan(startOffset = 5, endOffset = 8)

        assertTrue(span.containsAt(offset = 8, fileEndOffset = 8))
        assertFalse(span.containsAt(offset = 8, fileEndOffset = 10))
        assertTrue(span.containsAt(offset = 7, fileEndOffset = 10))
    }

    fun testRangeSpanIsTheLocationRangeOrAbsent() {
        assertEquals(TextSpan(10, 14), SemanticLocation(FileIdentity("src/xmake.lua"), 12, 10, 14).rangeSpan)
        assertNull(SemanticLocation(FileIdentity("src/xmake.lua"), 12).rangeSpan)
    }

    private fun assertFails(action: () -> Unit) {
        try {
            action()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }
}
