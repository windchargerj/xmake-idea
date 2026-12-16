package io.xmake.lang.xmake.ide.reference

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XMakeDeclaredNameNamespaceSyntaxTest {

    @Test
    fun testAcceptsShortAndFullyQualifiedNames() {
        assertTrue(XMakeQualifiedNameSyntax.isValid("lib"))
        assertTrue(XMakeQualifiedNameSyntax.isValid("a::lib"))
        assertTrue(XMakeQualifiedNameSyntax.isValid("a::b::lib"))
    }

    @Test
    fun testRejectsEmptyQualifiedSegments() {
        assertFalse(XMakeQualifiedNameSyntax.isValid("::lib"))
        assertFalse(XMakeQualifiedNameSyntax.isValid("a::"))
        assertFalse(XMakeQualifiedNameSyntax.isValid("a:: ::lib"))
        assertFalse(XMakeQualifiedNameSyntax.isValid(""))
    }

    @Test
    fun testRejectsQualifiedShortNamesForARenameTarget() {
        assertTrue(XMakeQualifiedNameSyntax.isValidShortName("base"))
        assertFalse(XMakeQualifiedNameSyntax.isValidShortName("  "))
        assertFalse(XMakeQualifiedNameSyntax.isValidShortName("a::lib"))
        assertFalse(XMakeQualifiedNameSyntax.isValidShortName(""))
    }
}
