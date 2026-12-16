package io.xmake.lang.xmake.analysis.modules

import io.xmake.lang.XMakeTestCase
import java.io.File

class XMakeModuleSearchStrategyTest : XMakeTestCase() {

    fun testRepeatedProcessSearchesKeepEnvironmentPathsAndSourceOrder() {
        val expected = XMakeModuleSearchEnvironment.environmentRoots(System::getenv, System.getProperty("user.home"))
            .map { it.localPath to it.source }

        repeat(3) {
            val roots = XMakeModuleSearchStrategy().searchRoots().map { it.localPath to it.source }
            assertEquals(expected, roots)
            assertEquals(roots.distinct(), roots)
        }
    }

    fun testRepeatedSearchesPreferProgramModulesOverCoreImports() {
        val installation = publishInstallation(
            "modules/demo.lua" to "function from_program() end",
            "core/sandbox/modules/import/demo.lua" to "function from_core() end",
        )
        val expectedPath = ModuleSearchFilesystemPaths.normalizePath(File(installation, "modules/demo.lua").path)

        repeat(3) {
            val search = XMakeModuleSearchStrategy(project)
            val module = requireNotNull(search.resolve("demo"))
            assertEquals(expectedPath, module.file.path)
            assertEquals(ModuleFileSource.XMAKE, module.source)
            assertEquals(ModuleSearchRootSource.XMAKE_MODULES, module.searchRootSource)
            assertEquals(ModuleFileKind.LUA_FILE, module.kind)
        }
    }
}
