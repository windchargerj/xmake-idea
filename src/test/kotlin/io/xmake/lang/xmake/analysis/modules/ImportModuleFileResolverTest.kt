package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import io.xmake.lang.XMakeTestCase
import java.io.File
import java.nio.file.Files

class ImportModuleFileResolverTest : XMakeTestCase() {

    fun testResolvesLocalLuaFileBeforeDirectoryModule() {
        val scriptFile = myFixture.addFileToProject("xmake.lua", "")
        val moduleFile = myFixture.addFileToProject("modules/priority.lua", "return {}")
        myFixture.addFileToProject(
            "modules/priority/xmake.lua",
            """
            add_rules("module.shared")
            """.trimIndent()
        )

        val resolved = ImportModuleFileResolver.resolveModuleFile(
            modulePath = "modules.priority",
            search = LocalModuleSearch(scriptDirectory = scriptFile.virtualFile.parent),
        )

        assertNotNull("Expected local lua module to resolve", resolved)
        resolved!!
        assertEquals(moduleFile.virtualFile.url, resolved.file.url)
        assertEquals(ModuleFileKind.LUA_FILE, resolved.kind)
        assertEquals(ModuleFileSource.LOCAL, resolved.source)
        assertEquals(ModuleSearchRootSource.SCRIPT_DIRECTORY, resolved.searchRootSource)
    }

    fun testResolvesNativeDirectoryModuleFromXmakeLua() {
        val scriptFile = myFixture.addFileToProject("xmake.lua", "")
        val projectFile = myFixture.addFileToProject(
            "foo/bar/xmake.lua",
            """
            add_rules("module.shared")
            """.trimIndent()
        )

        val resolved = ImportModuleFileResolver.resolveModuleFile(
            modulePath = "foo.bar",
            search = LocalModuleSearch(scriptDirectory = scriptFile.virtualFile.parent),
        )

        assertNotNull("Expected native directory module to resolve", resolved)
        resolved!!
        assertEquals(projectFile.virtualFile.parent.url, resolved.file.url)
        assertEquals(ModuleFileKind.NATIVE_SHARED, resolved.kind)
        assertEquals(ModuleFileSource.LOCAL, resolved.source)
        assertEquals(ModuleSearchRootSource.SCRIPT_DIRECTORY, resolved.searchRootSource)
    }

    fun testResolvesLuaDirectoryModuleFromScriptDirectory() {
        val scriptFile = myFixture.addFileToProject("xmake.lua", "")
        val moduleFile = myFixture.addFileToProject("modules/directory_module/init.lua", "return {}")

        val resolved = ImportModuleFileResolver.resolveModuleFile(
            modulePath = "modules.directory_module",
            search = LocalModuleSearch(scriptDirectory = scriptFile.virtualFile.parent),
        )

        assertNotNull("Expected lua directory module to resolve", resolved)
        resolved!!
        assertEquals(moduleFile.virtualFile.parent.url, resolved.file.url)
        assertEquals(ModuleFileKind.LUA_DIRECTORY, resolved.kind)
        assertEquals(ModuleFileSource.LOCAL, resolved.source)
        assertEquals(ModuleSearchRootSource.SCRIPT_DIRECTORY, resolved.searchRootSource)
    }

    fun testResolvesNativeBinaryDirectoryModuleFromXmakeLua() {
        val scriptFile = myFixture.addFileToProject("xmake.lua", "")
        val projectFile = myFixture.addFileToProject(
            "foo/binary/xmake.lua",
            """
            add_rules("module.binary")
            """.trimIndent()
        )

        val resolved = ImportModuleFileResolver.resolveModuleFile(
            modulePath = "foo.binary",
            search = LocalModuleSearch(scriptDirectory = scriptFile.virtualFile.parent),
        )

        assertNotNull("Expected native binary directory module to resolve", resolved)
        resolved!!
        assertEquals(projectFile.virtualFile.parent.url, resolved.file.url)
        assertEquals(ModuleFileKind.NATIVE_BINARY, resolved.kind)
        assertEquals(ModuleFileSource.LOCAL, resolved.source)
        assertEquals(ModuleSearchRootSource.SCRIPT_DIRECTORY, resolved.searchRootSource)
    }

    fun testResolvesModuleFromRelativeRootDirVirtualFile() {
        val scriptFile = myFixture.addFileToProject("project/xmake.lua", "")
        val moduleFile = myFixture.addFileToProject("project/vendor/rooted.lua", "return {}")
        myFixture.addFileToProject("project/rooted.lua", "return {}")

        val resolved = ImportModuleFileResolver.resolveModuleFile(
            modulePath = "rooted",
            search = LocalModuleSearch(
                scriptDirectory = scriptFile.virtualFile.parent,
                rootDir = "vendor",
            ),
        )

        assertNotNull("Expected relative rootDir module to resolve", resolved)
        resolved!!
        assertEquals(moduleFile.virtualFile.url, resolved.file.url)
        assertEquals(ModuleFileKind.LUA_FILE, resolved.kind)
        assertEquals(ModuleFileSource.LOCAL, resolved.source)
        assertEquals(ModuleSearchRootSource.ROOTDIR_RELATIVE_VIRTUAL, resolved.searchRootSource)
    }

    fun testResolvesModuleFromAbsoluteRootDir() {
        val scriptFile = myFixture.addFileToProject("project/xmake.lua", "")
        myFixture.addFileToProject("project/rooted.lua", "return {}")
        val absoluteRoot = Files.createTempDirectory("xmake-root-dir-").toFile()
        VfsRootAccess.allowRootAccess(testRootDisposable, absoluteRoot.absolutePath)

        try {
            val moduleFile = File(absoluteRoot, "rooted.lua")
            moduleFile.writeText("return {}")
            assertNotNull(
                "Expected fixture module to be visible in VFS",
                LocalFileSystem.getInstance().refreshAndFindFileByIoFile(moduleFile)
            )

            val resolved = ImportModuleFileResolver.resolveModuleFile(
                modulePath = "rooted",
                search = LocalModuleSearch(
                    scriptDirectory = scriptFile.virtualFile.parent,
                    rootDir = absoluteRoot.absolutePath,
                ),
            )

            assertNotNull("Expected absolute rootDir module to resolve", resolved)
            resolved!!
            assertEquals(ModuleSearchFilesystemPaths.normalizePath(moduleFile.path), resolved.file.path)
            assertEquals(ModuleFileKind.LUA_FILE, resolved.kind)
            assertEquals(ModuleFileSource.LOCAL, resolved.source)
            assertEquals(ModuleSearchRootSource.ROOTDIR_ABSOLUTE, resolved.searchRootSource)
        } finally {
            absoluteRoot.deleteRecursively()
        }
    }

    fun testNoLocalSkipsScriptDirectoryModules() {
        val scriptFile = myFixture.addFileToProject("xmake.lua", "")
        myFixture.addFileToProject("local_only_characterization_20260522.lua", "return {}")

        val resolved = ImportModuleFileResolver.resolveModuleFile(
            modulePath = "local_only_characterization_20260522",
            search = LocalModuleSearch(
                scriptDirectory = scriptFile.virtualFile.parent,
                noLocal = true,
            ),
        )

        assertNull("Expected noLocal to skip script directory modules", resolved)
    }

    fun testChildModulesSortsDeduplicatesAndExcludesCurrentRootFile() {
        val currentFile = myFixture.addFileToProject("current.lua", "")
        myFixture.addFileToProject("zeta.lua", "")
        myFixture.addFileToProject("alpha.lua", "")
        myFixture.addFileToProject("alpha/xmake.lua", "")
        myFixture.addFileToProject("beta/nested.lua", "")

        val children = ImportModuleFileResolver.childModules(
            parentPath = "",
            currentFileStem = currentFile.virtualFile.nameWithoutExtension,
            search = LocalModuleSearch(scriptDirectory = currentFile.virtualFile.parent),
            extensionChildModules = listOf("zeta", "omega", "alpha"),
        )

        assertEquals(listOf("alpha", "beta", "omega", "zeta"), children)
    }
}
