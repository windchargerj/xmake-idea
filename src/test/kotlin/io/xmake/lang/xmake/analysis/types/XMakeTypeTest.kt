package io.xmake.lang.xmake.analysis.types

import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class XMakeTypeTest : TestCase() {

    fun testModuleEqualityUsesPathAndUnknownMembersOnly() {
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
        assertFails { XMakeType.Module(ModulePath("")) }
        assertFails { XMakeType.Module(ModulePath("   ")) }
        assertFails { XMakeType.Instance(InstanceType("")) }
        assertFails { XMakeType.Instance(InstanceType("   ")) }
    }

    fun testModuleConstructorDoesNotCarryContext() {
        val module = XMakeType.Module(path = ModulePath("core.base.json"), hasUnknownMembers = true)

        assertEquals(ModulePath("core.base.json"), module.path)
        assertTrue(module.hasUnknownMembers)
        assertFalse(XMakeType.Module::class.java.declaredFields.any { it.name == "context" })
    }

    private fun assertFails(action: () -> Unit) {
        try {
            action()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }
}
