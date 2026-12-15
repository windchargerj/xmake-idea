package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import io.xmake.lang.XMakeTestCase
import java.io.File
import java.nio.file.Files

class ModuleFileFinderTest : XMakeTestCase() {

    fun testPrefersLuaFileBeforeDirectoryModule() {
        val script = myFixture.addFileToProject("xmake.lua", "")
        val luaFile = myFixture.addFileToProject("modules/priority.lua", "return {}")
        myFixture.addFileToProject("modules/priority/xmake.lua", "add_rules(\"module.shared\")")

        val candidate = ModuleFileFinder.findModule(
            ModuleSearchRoot(
                virtualFile = script.virtualFile.parent,
                source = ModuleSearchRootSource.SCRIPT_DIRECTORY,
            ),
            "modules/priority",
        )

        assertEquals(luaFile.virtualFile, candidate?.file)
        assertEquals(ModuleFileKind.LUA_FILE, candidate?.kind)
    }

    fun testRecognizesNarrowDoubleQuotedNativeRuleForms() {
        val script = myFixture.addFileToProject("xmake.lua", "")
        val binaryProject = myFixture.addFileToProject(
            "native/binary/xmake.lua",
            "add_rules(\"module.binary\")",
        )
        val sharedProject = myFixture.addFileToProject(
            "native/shared/xmake.lua",
            "add_rules(\"module.shared\")",
        )
        val root = ModuleSearchRoot(
            virtualFile = script.virtualFile.parent,
            source = ModuleSearchRootSource.SCRIPT_DIRECTORY,
        )

        val binary = ModuleFileFinder.findModule(root, "native/binary")
        val shared = ModuleFileFinder.findModule(root, "native/shared")

        assertEquals(binaryProject.virtualFile.parent, binary?.file)
        assertEquals(ModuleFileKind.NATIVE_BINARY, binary?.kind)
        assertEquals(sharedProject.virtualFile.parent, shared?.file)
        assertEquals(ModuleFileKind.NATIVE_SHARED, shared?.kind)
    }

    fun testRecognizesSingleQuotedAndSpacedNativeRuleForms() {
        val script = myFixture.addFileToProject("xmake.lua", "")
        val quoted = myFixture.addFileToProject(
            "native/quoted/xmake.lua",
            "add_rules( 'module.binary' )",
        )

        val candidate = ModuleFileFinder.findModule(
            ModuleSearchRoot(
                virtualFile = script.virtualFile.parent,
                source = ModuleSearchRootSource.SCRIPT_DIRECTORY,
            ),
            "native/quoted",
        )

        assertEquals(quoted.virtualFile.parent, candidate?.file)
        assertEquals(ModuleFileKind.NATIVE_BINARY, candidate?.kind)
    }

    fun testFindsLuaFileFromLocalPathRoot() {
        val root = Files.createTempDirectory("xmake-module-finder-").toFile()
        VfsRootAccess.allowRootAccess(testRootDisposable, root.absolutePath)
        try {
            val moduleFile = File(root, "local.lua").apply { writeText("return {}") }
            val virtualFile = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(moduleFile)
            assertNotNull(virtualFile)

            val candidate = ModuleFileFinder.findModule(
                ModuleSearchRoot(
                    localPath = root.path,
                    source = ModuleSearchRootSource.ROOTDIR_ABSOLUTE,
                ),
                "local",
            )

            assertEquals(virtualFile, candidate?.file)
            assertEquals(ModuleFileKind.LUA_FILE, candidate?.kind)
        } finally {
            root.deleteRecursively()
        }
    }
}
