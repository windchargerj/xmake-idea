package io.xmake.lang.xmake.analysis.modules

import junit.framework.TestCase

class IsPublicModuleFunctionNameTest : TestCase() {

    fun testAcceptsSimplePublicNameOnly() {
        assertTrue(isPublicModuleFunctionName("exported", emptySet()))
        assertFalse(isPublicModuleFunctionName("_private", emptySet()))
        assertFalse(isPublicModuleFunctionName("module.exported", emptySet()))
        assertFalse(isPublicModuleFunctionName("not-valid", emptySet()))
    }

    fun testRejectsExactCallerSuppliedScriptApiName() {
        assertFalse(isPublicModuleFunctionName("import", setOf("import")))
        assertTrue(isPublicModuleFunctionName("Import", setOf("import")))
    }
}
