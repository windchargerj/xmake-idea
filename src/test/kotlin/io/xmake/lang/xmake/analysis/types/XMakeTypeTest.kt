package io.xmake.lang.xmake.analysis.types

import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase
import org.junit.Assert.assertThrows

class XMakeTypeTest : TestCase() {

    fun testModuleEqualityDistinguishesPathsAndUnknownMembers() {
        val first = XMakeType.Module(ModulePath("core.base.json"), hasUnknownMembers = true)
        val second = XMakeType.Module(ModulePath("core.base.json"), hasUnknownMembers = true)
        val different = XMakeType.Module(ModulePath("core.base.path"), hasUnknownMembers = true)

        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
        assertFalse(first == different)
        assertFalse(first == XMakeType.Module(ModulePath("core.base.json"), hasUnknownMembers = false))
    }

    fun testInstanceEqualityUsesCanonicalInstanceType() {
        assertEquals(XMakeType.Instance(InstanceType("target")), XMakeType.Instance(InstanceType("target")))
        assertFalse(XMakeType.Instance(InstanceType("target")) == XMakeType.Instance(InstanceType("package")))
    }

    fun testRejectsBlankStableText() {
        for (blank in listOf("", "   ")) {
            assertThrows(IllegalArgumentException::class.java) { XMakeType.Module(ModulePath(blank)) }
            assertThrows(IllegalArgumentException::class.java) { XMakeType.Instance(InstanceType(blank)) }
        }
    }

    fun testOnlyImportedModulesAllowUnknownMembersByDefault() {
        val path = ModulePath("core.base.json")
        val imported = ImportedObjectKind.MODULE.toXMakeType(path) as XMakeType.Module
        val builtin = XMakeType.Module(path)

        assertEquals(path, imported.path)
        assertTrue(imported.hasUnknownMembers)
        assertEquals(path, builtin.path)
        assertFalse(builtin.hasUnknownMembers)
    }
}
