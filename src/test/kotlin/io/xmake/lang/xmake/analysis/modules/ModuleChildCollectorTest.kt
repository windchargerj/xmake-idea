package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase
import java.io.File
import java.nio.file.Files

class ModuleChildCollectorTest : XMakeTestCase() {

    fun testCollectsVirtualChildrenAndExcludesCurrentRootFile() {
        val currentFile = myFixture.addFileToProject("current.lua", "")
        myFixture.addFileToProject("zeta.LUA", "")
        myFixture.addFileToProject("alpha.lua", "")
        myFixture.addFileToProject("alpha/xmake.lua", "")
        myFixture.addFileToProject("beta/nested.lua", "")
        myFixture.addFileToProject("ignored.txt", "")

        val root = ModuleSearchRoot(
            virtualFile = currentFile.virtualFile.parent,
            source = ModuleSearchRootSource.SCRIPT_DIRECTORY,
        )
        val children = ModuleChildCollector.collect(
            roots = listOf(root),
            parentPath = "",
            currentFileStem = "current",
        )

        assertEquals(listOf("alpha", "beta", "zeta"), children)
    }

    fun testCollectsLocalChildrenFromNestedParent() {
        val root = Files.createTempDirectory("xmake-module-children-").toFile()
        try {
            val parent = File(root, "foo/bar").apply { mkdirs() }
            File(parent, "zeta.lua").writeText("")
            File(parent, "alpha.LUA").writeText("")
            File(parent, "alpha").mkdir()
            File(parent, "ignored.txt").writeText("")

            val searchRoot = ModuleSearchRoot(
                localPath = root.path,
                source = ModuleSearchRootSource.ROOTDIR_ABSOLUTE,
            )
            val children = ModuleChildCollector.collect(
                roots = listOf(searchRoot),
                parentPath = "foo.bar",
                currentFileStem = "zeta",
            )

            assertEquals(listOf("alpha", "zeta"), children)
        } finally {
            root.deleteRecursively()
        }
    }
}
