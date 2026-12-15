package io.xmake.lang.xmake.analysis.diagnostics

import junit.framework.TestCase

class XMakeDiagnosticSeverityTest : TestCase() {

    fun testSeverityValuesKeepExactOrder() {
        assertEquals(
            listOf(XMakeDiagnosticSeverity.WARNING, XMakeDiagnosticSeverity.ERROR),
            XMakeDiagnosticSeverity.entries.toList()
        )
    }
}
