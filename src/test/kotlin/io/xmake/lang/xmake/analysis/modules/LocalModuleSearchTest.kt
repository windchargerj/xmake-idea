package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase

class LocalModuleSearchTest : XMakeTestCase() {

    fun testScriptDirectoryPrecedesProjectModuleDirectories() {
        val script = myFixture.addFileToProject("xmake.lua", "")
        val module = myFixture.addFileToProject("modules/local.lua", "return {}")
        myFixture.addFileToProject("vendor/modules/local.lua", "return {}")

        val resolved = LocalModuleSearch(
            scriptDirectory = script.virtualFile.parent,
            moduleDirectories = listOf(requireNotNull(myFixture.findFileInTempDir("vendor"))),
        ).resolve("modules/local")

        assertEquals(module.virtualFile, resolved?.file)
        assertEquals(ModuleFileSource.LOCAL, resolved?.source)
        assertEquals(ModuleSearchRootSource.SCRIPT_DIRECTORY, resolved?.searchRootSource)
    }

    fun testRelativeRootDirReplacesTheScriptDirectoryBeforeSearchingProjectModules() {
        val script = myFixture.addFileToProject("project/xmake.lua", "")
        myFixture.addFileToProject("project/local.lua", "return {}")
        val rooted = myFixture.addFileToProject("project/vendor/local.lua", "return {}")
        myFixture.addFileToProject("shared/local.lua", "return {}")
        myFixture.addFileToProject("project/extra.lua", "return {}")
        val extra = myFixture.addFileToProject("shared/extra.lua", "return {}")

        val search = LocalModuleSearch(
            scriptDirectory = script.virtualFile.parent,
            rootDir = "vendor",
            moduleDirectories = listOf(requireNotNull(extra.virtualFile.parent)),
        )

        val resolved = search.resolve("local")
        assertEquals(rooted.virtualFile, resolved?.file)
        assertEquals(ModuleSearchRootSource.ROOTDIR_RELATIVE_VIRTUAL, resolved?.searchRootSource)

        val fallback = search.resolve("extra")
        assertEquals(extra.virtualFile, fallback?.file)
        assertEquals(ModuleSearchRootSource.MODULE_DIRECTORY, fallback?.searchRootSource)
    }

    fun testNoLocalSkipsTheScriptButKeepsProjectDirectoriesInDeclarationOrder() {
        val script = myFixture.addFileToProject("xmake.lua", "")
        myFixture.addFileToProject("local.lua", "return {}")
        val search = LocalModuleSearch(scriptDirectory = script.virtualFile.parent, noLocal = true)

        assertNull(search.resolve("local"))
        assertEquals(emptyList<String>(), ImportModuleFileResolver.childModules("", null, search))

        val first = myFixture.addFileToProject("z/local.lua", "return {}")
        val second = myFixture.addFileToProject("a/local.lua", "return {}")
        val resolved = LocalModuleSearch(
            scriptDirectory = script.virtualFile.parent,
            noLocal = true,
            moduleDirectories = listOf(first, second).map { requireNotNull(it.virtualFile.parent) },
        ).resolve("local")
        assertEquals(first.virtualFile, resolved?.file)
        assertEquals(ModuleSearchRootSource.MODULE_DIRECTORY, resolved?.searchRootSource)
    }
}
