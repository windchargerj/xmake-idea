package io.xmake.lang.xmake.script.modules

import junit.framework.TestCase

class ModuleTaxonomyTest : TestCase() {

    fun testModulesAndDirectoriesSupportMemberLookup() {
        assertTrue(ImportedObjectKind.MODULE.isModuleLike)
        assertTrue(ImportedObjectKind.DIRECTORY.isModuleLike)
        assertTrue(ImportedObjectKind.NATIVE_BINARY.isModuleLike)
        assertTrue(ImportedObjectKind.NATIVE_SHARED.isModuleLike)
    }

    fun testOnlyCallableIsNotModuleLike() {
        ImportedObjectKind.entries.forEach { kind ->
            assertEquals(kind != ImportedObjectKind.CALLABLE, kind.isModuleLike)
        }
    }
}
