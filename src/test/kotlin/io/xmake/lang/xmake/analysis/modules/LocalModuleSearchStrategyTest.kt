package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase

class LocalModuleSearchStrategyTest : XMakeTestCase() {

    fun testResolvesFromScriptDirectoryWithLocalProvenance() {
        val script = myFixture.addFileToProject("xmake.lua", "")
        val module = myFixture.addFileToProject("modules/local.lua", "return {}")

        val resolved = LocalModuleSearchStrategy(
            LocalModuleSearch(
                scriptDirectory = script.virtualFile.parent,
            )
        ).resolve("modules/local")

        assertEquals(module.virtualFile, resolved?.file)
        assertEquals(ModuleFileSource.LOCAL, resolved?.source)
        assertEquals(ModuleSearchRootSource.SCRIPT_DIRECTORY, resolved?.searchRootSource)
    }

    fun testRelativeRootDirOverridesScriptDirectory() {
        val script = myFixture.addFileToProject("project/xmake.lua", "")
        myFixture.addFileToProject("project/local.lua", "return {}")
        val rooted = myFixture.addFileToProject("project/vendor/local.lua", "return {}")

        val resolved = LocalModuleSearchStrategy(
            LocalModuleSearch(
                scriptDirectory = script.virtualFile.parent,
                rootDir = "vendor",
            )
        ).resolve("local")

        assertEquals(rooted.virtualFile, resolved?.file)
        assertEquals(ModuleSearchRootSource.ROOTDIR_RELATIVE_VIRTUAL, resolved?.searchRootSource)
    }

    fun testNoLocalDisablesResolutionAndChildCollection() {
        val script = myFixture.addFileToProject("xmake.lua", "")
        myFixture.addFileToProject("local.lua", "return {}")
        val strategy = LocalModuleSearchStrategy(
            LocalModuleSearch(
                scriptDirectory = script.virtualFile.parent,
                noLocal = true,
            )
        )

        assertNull(strategy.resolve("local"))
        assertEquals(emptyList<String>(), strategy.childModules("", null))
    }
}
