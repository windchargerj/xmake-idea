package io.xmake.lang.xmake.analysis.imports.syntax

import junit.framework.TestCase

class ModuleImportParseExceptionTest : TestCase() {

    fun testPreservesImportParseMessagePrefixAndCause() {
        val cause = IllegalArgumentException("bad literal")
        val exception = ModuleImportParseException("Invalid string literal", cause)

        assertEquals("Import parse error: Invalid string literal", exception.message)
        assertSame(cause, exception.cause)
    }

    fun testRemainsAnExceptionWithoutCatalogOrFinalDiagnosticIdentity() {
        assertTrue(Exception::class.java.isAssignableFrom(ModuleImportParseException::class.java))
        assertFalse(RuntimeException::class.java.isAssignableFrom(ModuleImportParseException::class.java))
    }
}
