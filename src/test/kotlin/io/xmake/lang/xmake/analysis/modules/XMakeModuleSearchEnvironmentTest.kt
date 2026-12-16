package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.xmake.catalog.api.XMakeInstallLayoutFact
import io.xmake.lang.xmake.catalog.api.XMakeRuntimeEnvironment
import java.io.File
import java.nio.file.Files
import junit.framework.TestCase

class XMakeModuleSearchEnvironmentTest : TestCase() {

    private fun withTempDirectory(test: (File) -> Unit) {
        val root = Files.createTempDirectory("xmake-environment-").toAbsolutePath().normalize().toFile()
        try {
            test(root)
        } finally {
            root.deleteRecursively()
        }
    }

    private val programName = if (File.separatorChar == '\\') "xmake.exe" else "xmake"

    fun testProgramDirectoryReadsXmakeProgramDirAlone() = withTempDirectory { root ->
        val program = root.resolve("installed xmake").apply { mkdir() }
        val bin = root.resolve("bin").apply { mkdir() }
        assertTrue(bin.resolve(programName).createNewFile())
        val env = mapOf(
            "XMAKE_PROGRAM_DIR" to program.path,
            "XMAKE_DIR" to root.path,
            "PATH" to bin.path,
        )

        assertEquals(program.invariantSeparatorsPath, XMakeModuleSearchEnvironment.programDirectory(env::get))
        assertNull(XMakeModuleSearchEnvironment.programDirectory(mapOf("XMAKE_DIR" to root.path)::get))
    }

    fun testPathUsesTheFirstProgramFileAndSkipsADirectoryWithTheSameName() = withTempDirectory { root ->
        val decoy = root.resolve("decoy")
        assertTrue(decoy.resolve(programName).mkdirs())
        val first = root.resolve("first").apply { mkdir() }
        val later = root.resolve("later").apply { mkdir() }
        assertTrue(first.resolve(programName).createNewFile())
        assertTrue(later.resolve(programName).createNewFile())
        val path = listOf(decoy, first, later).joinToString(File.pathSeparator) { it.path }
        val env = mapOf("XMAKE_PROGRAM_DIR" to " ", "XMAKE_DIR" to later.path, "PATH" to path)

        assertEquals(first.invariantSeparatorsPath, XMakeModuleSearchEnvironment.programDirectory(env::get))
        assertNull(XMakeModuleSearchEnvironment.programDirectory(mapOf("PATH" to decoy.path)::get))
    }

    fun testTheEnvironmentRootsAreTheModuleDirectoriesThatExistThere() = withTempDirectory { root ->
        val installation = root.resolve("tools/xmake")
        val programModules = installation.resolve("modules").apply { mkdirs() }
        val coreImport = installation.resolve("core/sandbox/modules/import").apply { mkdirs() }
        val home = root.resolve("home")
        val globalModules = home.resolve(".xmake/modules").apply { mkdirs() }
        val namedModules = root.resolve("named-modules").apply { mkdir() }
        val env = mapOf(
            "XMAKE_PROGRAM_DIR" to installation.path,
            "XMAKE_MODULES_DIR" to namedModules.path,
        )

        assertEquals(
            listOf(
                namedModules.invariantSeparatorsPath to ModuleSearchRootSource.XMAKE_ENV_MODULES,
                globalModules.invariantSeparatorsPath to ModuleSearchRootSource.XMAKE_GLOBAL_MODULES,
                programModules.invariantSeparatorsPath to ModuleSearchRootSource.XMAKE_MODULES,
                coreImport.invariantSeparatorsPath to ModuleSearchRootSource.XMAKE_CORE_IMPORT_MODULES,
            ),
            XMakeModuleSearchEnvironment.environmentRoots(env::get, home.path).map { it.localPath to it.source },
        )
    }

    fun testTheEnvironmentLeavesOutMissingDirectoriesAndHasNoRootsWithoutXmake() = withTempDirectory { root ->
        val installation = root.resolve("tools/xmake").apply { mkdirs() }
        val modules = root.resolve("modules")
        val env = mapOf("XMAKE_PROGRAM_DIR" to installation.path, "XMAKE_MODULES_DIR" to modules.path)

        assertTrue(XMakeModuleSearchEnvironment.environmentRoots(env::get, root.path).isEmpty())

        assertTrue(modules.mkdir())
        val withoutProgram = mapOf("XMAKE_MODULES_DIR" to modules.path)
        assertTrue(XMakeModuleSearchEnvironment.environmentRoots(withoutProgram::get, root.path).isEmpty())
    }

    private val configuredEnvironment = XMakeRuntimeEnvironment(
        installation = XMakeInstallLayoutFact(
            programDirectory = "Tools\\xmake",
            globalDirectory = "Home/.xmake",
            moduleDirectories = listOf("Vendor/modules/"),
        ),
    )

    private fun isOutsideDescriptions(
        path: String,
        ignoreCase: Boolean,
        environment: XMakeRuntimeEnvironment? = configuredEnvironment,
    ): Boolean = XMakeModuleSearchEnvironment.isOutsideDescriptions(
        path, environment, allowHostFallback = false, ignoreCase = ignoreCase,
    )

    fun testScriptAndModuleDirectoriesExcludeFilesUnderEitherCasePolicy() {
        listOf(
            "Tools/xmake/modules/package/tools/xmake.lua",
            "Tools\\xmake\\core\\base\\xmake.lua",
            "Tools/xmake/platforms/android/xmake.lua",
            "Tools/xmake/languages/c++/xmake.lua",
            "Home/.xmake/modules/x.lua",
            "Vendor/modules/x.lua",
        ).forEach { path ->
            assertTrue(path, isOutsideDescriptions(path, ignoreCase = true))
            assertTrue(path, isOutsideDescriptions(path, ignoreCase = false))
        }
    }

    fun testDirectoryMatchingRespectsFileSystemCaseSensitivity() {
        listOf(
            "tools/XMAKE/modules/x.lua",
            "Tools/xmake/Platforms/android/xmake.lua",
            "Home/.xmake/MODULES/x.lua",
            "vendor/modules/x.lua",
        ).forEach { path ->
            assertTrue(path, isOutsideDescriptions(path, ignoreCase = true))
            assertFalse(path, isOutsideDescriptions(path, ignoreCase = false))
        }
    }

    fun testDriveLetterCaseFollowsTheSamePolicyAsDirectoryNames() {
        // Compare two spellings only. Neither path needs to be absolute on the test host.
        val environment = XMakeRuntimeEnvironment(
            installation = XMakeInstallLayoutFact(programDirectory = "C:\\Tools\\xmake"),
        )
        val path = "c:/Tools/xmake/modules/x.lua"
        assertTrue(isOutsideDescriptions(path, ignoreCase = true, environment = environment))
        assertFalse(isOutsideDescriptions(path, ignoreCase = false, environment = environment))
    }

    fun testOtherDirectoriesAndSimilarPrefixesRemainEligibleForDescriptionChecks() {
        listOf(
            "Tools/xmake/rules/mode/xmake.lua",
            "Tools/xmake/toolchains/clang/xmake.lua",
            "Tools/xmake/modules-extra/xmake.lua",
            "Tools/xmake/platforms-extra/x.lua",
            "Tools/xmake-old/modules/x.lua",
            "Home/.xmake/modules-extra/x.lua",
            "Vendor/modules-extra/x.lua",
        ).forEach { path ->
            assertFalse(path, isOutsideDescriptions(path, ignoreCase = true))
            assertFalse(path, isOutsideDescriptions(path, ignoreCase = false))
        }
    }

    fun testReportedDescriptionsOverrideDirectoryRulesOnlyForTheReportedFile() {
        for (directory in listOf("Tools/xmake/modules", "Home/.xmake/modules", "Vendor/modules")) {
            val reported = configuredEnvironment.copy(descriptionFiles = listOf("$directory/./xmake.lua"))
            val path = "$directory/xmake.lua"
            assertFalse(path, isOutsideDescriptions(path, ignoreCase = false, environment = reported))
            assertFalse(path, isOutsideDescriptions("$directory/XMake.lua", ignoreCase = true, environment = reported))
            assertTrue(path, isOutsideDescriptions("$directory/XMake.lua", ignoreCase = false, environment = reported))
            assertTrue(path, isOutsideDescriptions("$directory/xmake.lua.bak", ignoreCase = true, environment = reported))
        }
    }

    fun testWithoutAnInstallationThePathAloneDoesNotExcludeDescriptions() {
        val path = "Tools/xmake/modules/x.lua"
        assertFalse(isOutsideDescriptions(path, ignoreCase = false, environment = null))
        assertFalse(isOutsideDescriptions(path, ignoreCase = true, environment = null))
    }

    fun testGlobalDirectoryLiesUnderXmakeGlobaldir() = withTempDirectory { root ->
        val customHome = root.resolve("custom home").apply { mkdir() }
        val roaming = root.resolve("roaming")
        assertTrue(roaming.resolve(".xmake").mkdirs())
        val env = mapOf(
            "XMAKE_GLOBALDIR" to customHome.path,
            "APPDATA" to roaming.path,
            "LOCALAPPDATA" to root.resolve("local").path,
        )
        val expected = customHome.resolve(".xmake").invariantSeparatorsPath

        assertEquals(expected, XMakeModuleSearchEnvironment.globalDirectory(env::get, root.path))
        assertEquals(expected, XMakeModuleSearchEnvironment.windowsGlobalDirectory(env::get, root.path))
    }

    fun testGlobalDirectoryOnWindowsKeepsTheOldAppdataLayoutWhileItExists() = withTempDirectory { root ->
        val roaming = root.resolve("roaming")
        val oldLayout = roaming.resolve(".xmake").apply { mkdirs() }
        val env = mapOf("APPDATA" to roaming.path, "LOCALAPPDATA" to root.resolve("local").path)

        assertEquals(
            oldLayout.invariantSeparatorsPath,
            XMakeModuleSearchEnvironment.windowsGlobalDirectory(env::get, root.path),
        )
    }

    fun testGlobalDirectoryUsesLocalAppdataOnWindowsAndTheHomeDirectoryElsewhere() = withTempDirectory { root ->
        val home = root.resolve("home").apply { mkdir() }
        val roaming = root.resolve("roaming")
        assertTrue(roaming.mkdir())
        val local = root.resolve("local").apply { mkdir() }
        val env = mapOf("APPDATA" to roaming.path, "LOCALAPPDATA" to local.path)

        // The roaming directory exists, but it has no legacy .xmake directory.
        assertEquals(
            local.resolve(".xmake").invariantSeparatorsPath,
            XMakeModuleSearchEnvironment.windowsGlobalDirectory(env::get, home.path),
        )
        val expectedHome = home.resolve(".xmake").invariantSeparatorsPath
        assertEquals(expectedHome, XMakeModuleSearchEnvironment.globalDirectory(env::get, home.path))
        val withoutLocal = mapOf("APPDATA" to roaming.path)
        assertEquals(expectedHome, XMakeModuleSearchEnvironment.windowsGlobalDirectory(withoutLocal::get, home.path))
    }
}
