package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase

class ResolvedModuleFileTest : XMakeTestCase() {

    fun testResolutionKeepsTheFileKindAndOriginOfTheWinningRoot() {
        val file = myFixture.addFileToProject("modules/demo.lua", "return {}").virtualFile
        val directory = myFixture.addFileToProject("other/demo/init.lua", "return {}").virtualFile.parent
        val scriptRoot = ModuleSearchRoot(virtualFile = file.parent, source = ModuleSearchRootSource.SCRIPT_DIRECTORY)
        val moduleRoot = ModuleSearchRoot(virtualFile = directory.parent, source = ModuleSearchRootSource.MODULE_DIRECTORY)

        val fromScript = requireNotNull(
            ModuleFileFinder.resolve(listOf(scriptRoot, moduleRoot), "demo", ModuleFileSource.LOCAL)
        )
        assertEquals(file, fromScript.file)
        assertEquals(ModuleFileKind.LUA_FILE, fromScript.kind)
        assertEquals(ModuleFileSource.LOCAL, fromScript.source)
        assertEquals(ModuleSearchRootSource.SCRIPT_DIRECTORY, fromScript.searchRootSource)

        val fromModuleDirectory = requireNotNull(
            ModuleFileFinder.resolve(listOf(moduleRoot, scriptRoot), "demo", ModuleFileSource.LOCAL)
        )
        assertEquals(directory, fromModuleDirectory.file)
        assertEquals(ModuleFileKind.LUA_DIRECTORY, fromModuleDirectory.kind)
        assertEquals(ModuleSearchRootSource.MODULE_DIRECTORY, fromModuleDirectory.searchRootSource)
        assertFalse(fromScript == fromModuleDirectory)
    }

    fun testResolutionPreservesTheSearchOriginEvenWhenTheFileIsTheSame() {
        val file = myFixture.addFileToProject("modules/demo.lua", "return {}").virtualFile
        for (source in ModuleFileSource.entries) {
            for (origin in ModuleSearchRootSource.entries) {
                val root = ModuleSearchRoot(virtualFile = file.parent, source = origin)
                val resolved = requireNotNull(ModuleFileFinder.resolve(listOf(root), "demo", source))
                assertEquals(file, resolved.file)
                assertEquals(source, resolved.source)
                assertEquals(origin, resolved.searchRootSource)
                assertEquals(resolved, ModuleFileFinder.resolve(listOf(root), "demo", source))
            }
        }
    }
}
