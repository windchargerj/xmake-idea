package io.xmake.lang.xmake.analysis.modules

import java.io.File
import java.nio.file.Files
import junit.framework.TestCase

class XMakeModuleSearchEnvironmentTest : TestCase() {

    /** `os.programdir()` comes from `XMAKE_PROGRAM_DIR`; where the environment names none, it is
     *  the directory of the `xmake` the PATH names, the first one. `XMAKE_DIR` is no variable of
     *  xmake's. */
    fun testProgramDirectoryReadsXmakeProgramDirAlone() {
        val root = Files.createTempDirectory("xmake-program-dir-").toFile()
        try {
            val empty = File(root, "empty").apply { mkdirs() }
            val bin = File(root, "bin").apply { mkdirs() }
            val later = File(root, "later").apply { mkdirs() }
            listOf(bin, later).forEach { directory ->
                File(directory, "xmake").createNewFile()
                File(directory, "xmake.exe").createNewFile()
            }
            val path = listOf(empty.path, bin.path, later.path).joinToString(File.pathSeparator)

            assertEquals(
                "C:/Tools/xmake",
                XMakeModuleSearchEnvironment.programDirectory(
                    mapOf("XMAKE_PROGRAM_DIR" to "C:\\Tools\\xmake", "XMAKE_DIR" to "C:\\Nowhere", "PATH" to path)::get,
                ),
            )
            assertEquals(
                ModuleSearchFilesystemPaths.normalizePath(bin.path),
                XMakeModuleSearchEnvironment.programDirectory(mapOf("XMAKE_DIR" to "C:\\Nowhere", "PATH" to path)::get),
            )
            assertNull(XMakeModuleSearchEnvironment.programDirectory(mapOf("XMAKE_DIR" to "C:\\Nowhere", "PATH" to empty.path)::get))
            assertNull(XMakeModuleSearchEnvironment.programDirectory(mapOf("XMAKE_DIR" to "C:\\Nowhere")::get))
        } finally {
            root.deleteRecursively()
        }
    }

    /** xmake searches, in this order, the modules `XMAKE_MODULES_DIR` names, the global ones,
     *  the installation's and its core's, as the `module_directories` of its dump list them. */
    fun testTheEnvironmentRootsAreTheModuleDirectoriesThatExistThere() {
        val root = Files.createTempDirectory("xmake-env-roots-").toFile()
        try {
            val installation = File(root, "tools/xmake").apply { mkdirs() }
            val programModules = File(installation, "modules").apply { mkdirs() }
            val coreImport = File(installation, "core/sandbox/modules/import").apply { mkdirs() }
            val globalModules = File(root, "home/.xmake/modules").apply { mkdirs() }
            val namedModules = File(root, "named-modules").apply { mkdirs() }
            val env = mapOf(
                "XMAKE_PROGRAM_DIR" to installation.path,
                "XMAKE_MODULES_DIR" to namedModules.path,
            )
            val home = File(root, "home").path

            assertEquals(
                listOf(
                    ModuleSearchFilesystemPaths.normalizePath(namedModules.path) to ModuleSearchRootSource.XMAKE_ENV_MODULES,
                    ModuleSearchFilesystemPaths.normalizePath(globalModules.path) to ModuleSearchRootSource.XMAKE_GLOBAL_MODULES,
                    ModuleSearchFilesystemPaths.normalizePath(programModules.path) to ModuleSearchRootSource.XMAKE_MODULES,
                    ModuleSearchFilesystemPaths.normalizePath(coreImport.path) to ModuleSearchRootSource.XMAKE_CORE_IMPORT_MODULES,
                ),
                XMakeModuleSearchEnvironment.environmentRoots(env::get, home).map { it.localPath to it.source },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    /** A directory the environment names that is not there is no root, and an environment that
     *  names no xmake has none. */
    fun testTheEnvironmentLeavesOutDirectoriesThatAreNotThereAndHasNoneWithoutXmake() {
        val root = Files.createTempDirectory("xmake-env-none-").toFile()
        try {
            val installation = File(root, "tools/xmake").apply { mkdirs() }
            val named = mapOf(
                "XMAKE_PROGRAM_DIR" to installation.path,
                "XMAKE_MODULES_DIR" to File(root, "not-there").path,
            )
            val home = File(root, "home").path

            assertTrue(XMakeModuleSearchEnvironment.environmentRoots(named::get, home).isEmpty())
            assertTrue(XMakeModuleSearchEnvironment.environmentRoots(emptyMap<String, String>()::get, home).isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    /** xmake runs the files under its installation's `modules` and `core` as scripts, and
     *  loads those under `platforms` and `languages` as one scope each; the rest are
     *  descriptions. */
    fun testTheInstallationFilesOutsideDescriptionsLieUnderFourDirectories() {
        val programDirectory = "C:\\Tools\\xmake"

        listOf(
            "C:/Tools/xmake/modules/package/tools/xmake.lua",
            "C:\\Tools\\xmake\\core\\base\\xmake.lua",
            "c:/tools/XMAKE/modules/x.lua",
            "C:/Tools/xmake/platforms/android/xmake.lua",
            "C:/Tools/xmake/languages/c++/xmake.lua",
        ).forEach { path ->
            assertTrue(path, XMakeModuleSearchEnvironment.isOutsideDescriptionsIgnoringCase(path, programDirectory))
        }

        listOf(
            "C:/Tools/xmake/rules/mode/xmake.lua",
            "C:/Tools/xmake/toolchains/clang/xmake.lua",
            "C:/Tools/xmake/modules-extra/xmake.lua",
            "C:/Tools/xmake/platforms-extra/x.lua",
        ).forEach { path ->
            assertFalse(path, XMakeModuleSearchEnvironment.isOutsideDescriptionsIgnoringCase(path, programDirectory))
        }

        assertFalse(
            XMakeModuleSearchEnvironment.isOutsideDescriptionsMatchingCase("C:/Tools/xmake/modules/x.lua", null),
        )
    }

    /** `global.directory()` puts `.xmake` under `XMAKE_GLOBALDIR`. */
    fun testGlobalDirectoryLiesUnderXmakeGlobaldir() {
        val directory = XMakeModuleSearchEnvironment.windowsGlobalDirectory(
            env = { name -> mapOf("XMAKE_GLOBALDIR" to "D:\\xmake-home", "LOCALAPPDATA" to "C:\\Users\\u\\AppData\\Local")[name] },
            home = "C:\\Users\\u",
        )

        assertEquals("D:/xmake-home/.xmake", directory)
    }

    /** On Windows xmake keeps the old `%APPDATA%/.xmake` while it exists. */
    fun testGlobalDirectoryOnWindowsKeepsTheOldAppdataLayoutWhileItExists() {
        val oldLayout = Files.createTempDirectory("xmake-old-layout").resolve(".xmake")
        Files.createDirectory(oldLayout)
        try {
            val env = mapOf("APPDATA" to oldLayout.parent.toString(), "LOCALAPPDATA" to "C:\\Users\\u\\AppData\\Local")

            assertEquals(
                ModuleSearchFilesystemPaths.normalizePath(oldLayout.toString()),
                XMakeModuleSearchEnvironment.windowsGlobalDirectory(env::get, home = "C:\\Users\\u"),
            )
        } finally {
            Files.delete(oldLayout)
            Files.delete(oldLayout.parent)
        }
    }

    /** `~` is `%LOCALAPPDATA%` to xmake on Windows, and `%APPDATA%` counts on no other system. */
    fun testGlobalDirectoryUsesLocalAppdataOnWindowsAndTheHomeDirectoryElsewhere() {
        val env = mapOf("APPDATA" to "C:\\Users\\u\\AppData\\Roaming", "LOCALAPPDATA" to "C:\\Users\\u\\AppData\\Local")

        assertEquals(
            "C:/Users/u/AppData/Local/.xmake",
            XMakeModuleSearchEnvironment.windowsGlobalDirectory(env::get, home = "C:\\Users\\u"),
        )
        assertEquals(
            "C:/Users/u/.xmake",
            XMakeModuleSearchEnvironment.globalDirectory(env::get, home = "C:\\Users\\u"),
        )
    }
}
