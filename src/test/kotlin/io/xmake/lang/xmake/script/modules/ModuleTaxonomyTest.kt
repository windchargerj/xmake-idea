package io.xmake.lang.xmake.script.modules

import junit.framework.TestCase

class ModuleTaxonomyTest : TestCase() {

    fun testImportedObjectKindsPreserveTheCompleteCanonicalTaxonomy() {
        assertEquals(
            listOf(
                ImportedObjectKind.MODULE,
                ImportedObjectKind.DIRECTORY,
                ImportedObjectKind.NATIVE_BINARY,
                ImportedObjectKind.NATIVE_SHARED,
                ImportedObjectKind.CALLABLE
            ),
            ImportedObjectKind.entries
        )
    }

    fun testOnlyCallableIsNotModuleLike() {
        ImportedObjectKind.entries.forEach { kind ->
            assertEquals(kind != ImportedObjectKind.CALLABLE, kind.isModuleLike)
        }
    }
}
