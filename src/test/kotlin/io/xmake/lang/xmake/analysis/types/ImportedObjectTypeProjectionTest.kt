package io.xmake.lang.xmake.analysis.types

import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ImportedObjectTypeProjectionTest : TestCase() {

    fun testModuleKindKeepsItsPathAndAnOpenMemberList() {
        assertEquals(
            XMakeType.Module(ModulePath("core.base.json"), hasUnknownMembers = true),
            ImportedObjectKind.MODULE.toXMakeType(ModulePath("core.base.json"))
        )
    }

    fun testCallableKindProjectsToFunction() {
        assertSame(
            XMakeType.Function,
            ImportedObjectKind.CALLABLE.toXMakeType(ModulePath("core.base.json.callable"))
        )
    }

    fun testNonModuleNonCallableKindsProjectToUnknown() {
        listOf(
            ImportedObjectKind.DIRECTORY,
            ImportedObjectKind.NATIVE_BINARY,
            ImportedObjectKind.NATIVE_SHARED
        ).forEach { kind ->
            assertSame(
                XMakeType.Unknown,
                kind.toXMakeType(ModulePath("core.base.json.${kind.name.lowercase()}"))
            )
        }
    }
}
