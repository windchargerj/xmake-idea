package io.xmake.lang.xmake.analysis.arguments

import io.xmake.lang.xmake.description.scope.XMakeDeclaredNameArguments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XMakeDeclaredNameArgumentsTest {

    @Test
    fun requireConfsNamesPackagesOnlyAtTheFirstTopLevelPosition() {
        assertEquals("package", XMakeDeclaredNameArguments.entryKeywordOf("add_requireconfs", null))
        assertTrue(XMakeDeclaredNameArguments.isTopLevelNameAt("add_requireconfs", 0))
        assertFalse(XMakeDeclaredNameArguments.isTopLevelNameAt("add_requireconfs", 1))
        assertEquals(ArgumentSemantic.NONE, ArgumentSemanticRegistry.semanticsFor("add_requireconfs", 1))
    }

    @Test
    fun requireConfsAcceptsNamesFromTheFirstArray() {
        assertTrue(XMakeDeclaredNameArguments.isArrayNameAt("add_requireconfs", 0))
        assertFalse(XMakeDeclaredNameArguments.isArrayNameAt("add_requireconfs", 1))
    }

    @Test
    fun requiresNamesEveryVariadicPositionDirectlyOrInsideAnArray() {
        assertTrue(XMakeDeclaredNameArguments.isTopLevelNameAt("add_requires", 2))
        assertTrue(XMakeDeclaredNameArguments.isArrayNameAt("add_requires", 0))
    }

    @Test
    fun depsFollowTheScopeTheyAreWrittenIn() {
        assertEquals("option", XMakeDeclaredNameArguments.entryKeywordOf("add_deps", "option"))
        assertNull(XMakeDeclaredNameArguments.entryKeywordOf("add_deps", null))
        assertNull(XMakeDeclaredNameArguments.entryKeywordOf("set_kind", null))
        assertFalse(XMakeDeclaredNameArguments.apis.contains("set_kind"))
    }
}
