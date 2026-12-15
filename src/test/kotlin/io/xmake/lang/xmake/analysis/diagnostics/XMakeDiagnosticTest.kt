package io.xmake.lang.xmake.analysis.diagnostics

import io.xmake.lang.xmake.language.source.FileIdentity
import io.xmake.lang.xmake.language.source.SemanticLocation
import junit.framework.TestCase

class XMakeDiagnosticTest : TestCase() {

    fun testBlankMessageIsRejected() {
        try {
            diagnostic(message = " ")
            fail("Expected blank diagnostic message to be rejected")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains("message"))
        }
    }

    fun testDiagnosticKeepsLocationSeverityAndKind() {
        val location = SemanticLocation(
            fileIdentity = FileIdentity("xmake.lua"),
            offset = 4,
            rangeStartOffset = 2,
            rangeEndOffset = 8
        )

        val diagnostic = diagnostic(
            location = location,
            message = "API is not available here",
            severity = XMakeDiagnosticSeverity.ERROR,
            kind = XMakeDiagnosticKind.VALIDATION_ERROR
        )

        assertEquals(location, diagnostic.location)
        assertEquals("API is not available here", diagnostic.message)
        assertEquals(XMakeDiagnosticSeverity.ERROR, diagnostic.severity)
        assertEquals(XMakeDiagnosticKind.VALIDATION_ERROR, diagnostic.kind)
    }

    private fun diagnostic(
        location: SemanticLocation = SemanticLocation(FileIdentity("xmake.lua"), 0, 0, 1),
        message: String = "message",
        severity: XMakeDiagnosticSeverity = XMakeDiagnosticSeverity.ERROR,
        kind: XMakeDiagnosticKind = XMakeDiagnosticKind.VALIDATION_ERROR
    ): XMakeDiagnostic =
        XMakeDiagnostic(
            location = location,
            message = message,
            severity = severity,
            kind = kind
        )
}
