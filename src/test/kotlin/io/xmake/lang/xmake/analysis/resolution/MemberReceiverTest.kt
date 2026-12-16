package io.xmake.lang.xmake.analysis.resolution

import io.xmake.lang.xmake.analysis.lookup.InferredValue
import io.xmake.lang.xmake.analysis.modules.ModuleExports
import io.xmake.lang.xmake.analysis.types.XMakeType
import io.xmake.lang.xmake.script.instances.InstanceType
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class MemberReceiverTest : TestCase() {
    fun testOnlyTheRootOfAModulePathIsAnAlias() {
        val value = InferredValue(XMakeType.Module(ModulePath("core.base"), hasUnknownMembers = true))
        val receiver = value.memberReceiver("base.json", MemberAccess.DOT) as MemberReceiver.Module
        assertEquals("core.base.json", receiver.path.value)
        assertTrue(receiver.hasUnknownMembers)
    }

    fun testUnknownAndIncompatibleAccessRemainDistinct() {
        val module = InferredValue(XMakeType.Module(ModulePath("path")))
        val instance = InferredValue(XMakeType.Instance(InstanceType("target")))
        assertTrue(instance.memberReceiver("t", MemberAccess.DOT) is MemberReceiver.Incompatible)
        assertTrue(module.memberReceiver("path", MemberAccess.COLON) is MemberReceiver.Incompatible)
        assertEquals(MemberReceiver.Unknown, module.memberReceiver("path", MemberAccess.UNKNOWN))
        assertEquals(MemberReceiver.Unknown, InferredValue(XMakeType.Unknown).memberReceiver("t", MemberAccess.COLON))
    }

    fun testDirectoryImportsStillCarryTheirExportsWithUnknownLuaType() {
        val directory = ModuleExports("plugins", apis = emptyList(), kind = ImportedObjectKind.DIRECTORY)
        val receiver = InferredValue(directory).memberReceiver("p", MemberAccess.DOT) as MemberReceiver.Module
        assertEquals("plugins", receiver.path.value)
        assertEquals(directory, receiver.exactBinding)
        assertEquals(XMakeType.Unknown, receiver.value.type)
    }
}
