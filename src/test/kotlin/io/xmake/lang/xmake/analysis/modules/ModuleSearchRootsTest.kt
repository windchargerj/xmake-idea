package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase
import java.io.File
import java.nio.file.Files

class ModuleSearchRootsTest : XMakeTestCase() {

    fun testIdentityPrefersVirtualFileUrl() {
        val file = myFixture.addFileToProject("modules/demo.lua", "return {}").virtualFile
        val root = ModuleSearchRoot(
            virtualFile = file,
            localPath = "fallback",
            source = ModuleSearchRootSource.SCRIPT_DIRECTORY,
        )

        assertEquals(file.url, root.identity)
    }

    fun testAddRootRejectsMissingIdentityAndKeepsFirstOccurrence() {
        val roots = linkedMapOf<String, ModuleSearchRoot>()
        roots.addRoot(null)
        roots.addRoot(ModuleSearchRoot(source = ModuleSearchRootSource.SCRIPT_DIRECTORY))

        val first = ModuleSearchRoot(
            localPath = "same-root",
            source = ModuleSearchRootSource.ROOTDIR_ABSOLUTE,
        )
        val duplicate = first.copy(source = ModuleSearchRootSource.XMAKE_MODULES)
        roots.addRoot(first)
        roots.addRoot(duplicate)

        assertEquals(mapOf("same-root" to first), roots)
    }

    fun testAddLocalPathRootNormalizesDirectoriesAndRejectsFiles() {
        val directory = Files.createTempDirectory("xmake-module-root-").toFile()
        val regularFile = File(directory, "module.lua").apply { writeText("return {}") }
        try {
            val roots = mutableListOf<ModuleSearchRoot>()
            roots.addLocalPathRoot(directory.path, ModuleSearchRootSource.XMAKE_MODULES)
            roots.addLocalPathRoot(regularFile.path, ModuleSearchRootSource.XMAKE_MODULES)

            assertEquals(1, roots.size)
            assertEquals(ModuleSearchFilesystemPaths.normalizePath(directory.path), roots.single().localPath)
            assertEquals(ModuleSearchRootSource.XMAKE_MODULES, roots.single().source)
        } finally {
            directory.deleteRecursively()
        }
    }
}
