package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase

class ResolvedModuleFileTest : XMakeTestCase() {

    fun testPreservesResolvedFileFieldsCopyAndEquality() {
        val file = myFixture.addFileToProject("modules/demo.lua", "return {}").virtualFile
        val resolved = ResolvedModuleFile(
            file = file,
            kind = ModuleFileKind.LUA_FILE,
            source = ModuleFileSource.LOCAL,
            searchRootSource = ModuleSearchRootSource.SCRIPT_DIRECTORY,
        )

        assertSame(file, resolved.file)
        assertEquals(ModuleFileKind.LUA_FILE, resolved.kind)
        assertEquals(ModuleFileSource.LOCAL, resolved.source)
        assertEquals(ModuleSearchRootSource.SCRIPT_DIRECTORY, resolved.searchRootSource)
        assertEquals(resolved, resolved.copy())
        assertNotSame(resolved, resolved.copy())
        assertFalse(resolved == resolved.copy(kind = ModuleFileKind.LUA_DIRECTORY))
    }

    fun testPreservesEnumNamesAndOrder() {
        assertEquals(listOf("LOCAL", "XMAKE"), ModuleFileSource.entries.map { it.name })
        assertEquals(
            listOf("LUA_FILE", "LUA_DIRECTORY", "NATIVE_BINARY", "NATIVE_SHARED"),
            ModuleFileKind.entries.map { it.name },
        )
        assertEquals(
            listOf(
                "SCRIPT_DIRECTORY",
                "ROOTDIR_ABSOLUTE",
                "ROOTDIR_RELATIVE_VIRTUAL",
                "ROOTDIR_RELATIVE_LOCAL_PATH",
                "XMAKE_ENV_MODULES",
                "XMAKE_GLOBAL_MODULES",
                "XMAKE_MODULES",
                "XMAKE_CORE_IMPORT_MODULES",
                "MODULE_DIRECTORY",
            ),
            ModuleSearchRootSource.entries.map { it.name },
        )
    }
}
