package io.xmake.lang.xmake.analysis.modules

import com.intellij.execution.wsl.WSLDistribution
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.testFramework.registerOrReplaceServiceInstance
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.imports.importsAt
import io.xmake.lang.xmake.catalog.FakeXMakeCatalogSource
import io.xmake.lang.xmake.catalog.XMakeCatalogSource
import io.xmake.lang.xmake.language.xmakeCatalogSource
import io.xmake.project.language.XMakeApis
import io.xmake.project.language.XMakeInstallLayout
import io.xmake.project.language.withLocalPaths
import io.xmake.project.toolkit.Toolkit
import io.xmake.project.toolkit.ToolkitHost
import io.xmake.project.toolkit.ToolkitHostType
import io.xmake.run.command.RemotePathMapper
import java.io.File
import java.nio.file.Files

class XMakeProjectModuleSearchTest : XMakeTestCase() {

    fun testConfiguredRuntimeNeverBorrowsHostDirectoriesWhileWaitingForItsLayout() {
        val source = project.xmakeCatalogSource as FakeXMakeCatalogSource
        val search = XMakeModuleSearchStrategy(project)
        source.allowHostFallback = true
        clearApiCatalog()
        assertSame(ModuleInstallation.HostFallback, XMakeModuleSearchEnvironment.installation(project))
        assertEquals(XMakeModuleSearchEnvironment.environmentRoots, search.searchRoots())

        source.allowHostFallback = false
        fun checkUnavailable() {
            assertSame(ModuleInstallation.Unavailable, XMakeModuleSearchEnvironment.installation(project))
            assertTrue(search.searchRoots().isEmpty())
            assertNull(XMakeModuleSearchEnvironment.programDirectory(project))
            assertNull(XMakeModuleSearchEnvironment.globalDirectory(project))
            assertNull(XMakeModuleSearchEnvironment.builtinIncludesDirectory(project))
        }
        checkUnavailable()
        publishXMakeApis(XMakeApis())
        checkUnavailable()

        source.allowHostFallback = true
        assertSame(ModuleInstallation.HostFallback, XMakeModuleSearchEnvironment.installation(project))
        assertEquals(XMakeModuleSearchEnvironment.environmentRoots, search.searchRoots())
    }

    fun testUnmappedInstallationHasNoHostGlobalOrBuiltinDirectory() {
        publishXMakeApis(XMakeApis(installLayout = XMakeInstallLayout()))
        assertTrue(XMakeModuleSearchEnvironment.installation(project) is ModuleInstallation.Configured)
        assertNull(XMakeModuleSearchEnvironment.globalDirectory(project))
        assertNull(XMakeModuleSearchEnvironment.builtinIncludesDirectory(project))
        assertTrue(XMakeModuleSearchStrategy(project).searchRoots().isEmpty())
    }

    fun testMissingModuleDirectoryAppearsWithoutAnotherCatalogRefresh() {
        val root = temporaryDirectory("xmake-new-module-root-")
        VfsRootAccess.allowRootAccess(testRootDisposable, root.absolutePath)
        val modules = File(root, "modules")
        publishXMakeApis(XMakeApis(installLayout = XMakeInstallLayout(moduleDirectories = listOf(modules.path))))
        val search = XMakeModuleSearchStrategy(project)
        assertNotNull(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(root))
        assertTrue(search.searchRoots().isEmpty())
        assertTrue(modules.mkdir())
        assertNotNull(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(modules))
        assertEquals(ModuleSearchFilesystemPaths.normalizePath(modules.path), search.searchRoots().single().localPath)
    }

    fun testSnapshotModuleDirectoriesResolveInOrderAndFollowSnapshotUpdates() {
        val root = Files.createTempDirectory("xmake-snapshot-roots-").toFile()
        VfsRootAccess.allowRootAccess(testRootDisposable, root.absolutePath)
        try {
            val envModules = File(root, "env-modules").apply { mkdirs() }
            val globalDir = File(root, "global")
            val globalModules = File(globalDir, "modules").apply { mkdirs() }
            val programDir = File(root, "portable/share/xmake")
            val programModules = File(programDir, "modules").apply { mkdirs() }
            val coreImport = File(programDir, "core/sandbox/modules/import").apply { mkdirs() }
            val secondProgramDir = File(root, "second/share/xmake")
            val secondModules = File(secondProgramDir, "modules").apply { mkdirs() }

            val firstFile = File(globalModules, "ordered_mod.lua").apply {
                writeText("function from_global() end")
            }
            val secondFile = File(programModules, "ordered_mod.lua").apply {
                writeText("function from_program() end")
            }
            val coreFile = File(coreImport, "core_only.lua").apply {
                writeText("local m = {}\nfunction m.core_api() end\nreturn m")
            }
            val updatedFile = File(secondModules, "ordered_mod.lua").apply {
                writeText("function from_second() end")
            }
            listOf(firstFile, secondFile, coreFile, updatedFile).forEach { file ->
                assertNotNull(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(file))
            }

            publishXMakeApis(
                XMakeApis(
                    installLayout = XMakeInstallLayout(
                        programDirectory = programDir.path,
                        globalDirectory = globalDir.path,
                        moduleDirectories = listOf(
                            envModules.path,
                            globalModules.path,
                            programModules.path,
                            coreImport.path,
                        ),
                    ),
                ),
            )

            val roots = XMakeModuleSearchStrategy(project).searchRoots()
            assertEquals(
                listOf(
                    ModuleSearchFilesystemPaths.normalizePath(envModules.path) to ModuleSearchRootSource.XMAKE_ENV_MODULES,
                    ModuleSearchFilesystemPaths.normalizePath(globalModules.path) to ModuleSearchRootSource.XMAKE_GLOBAL_MODULES,
                    ModuleSearchFilesystemPaths.normalizePath(programModules.path) to ModuleSearchRootSource.XMAKE_MODULES,
                    ModuleSearchFilesystemPaths.normalizePath(coreImport.path) to ModuleSearchRootSource.XMAKE_CORE_IMPORT_MODULES,
                ),
                roots.map { it.localPath to it.source },
            )

            val file = configureXMakeLua(
                """
                target("demo")
                    on_load(function (target)
                        import("ordered_mod")
                        import("core_only")
                        ordered_mod.from_global()
                    end)
                target_end()
                """.trimIndent(),
            )
            val useSite = file.findElementAt(file.text.indexOf("from_global"))
            val firstView = file.importsAt(useSite)
            assertEquals(
                listOf("from_global"),
                firstView.resolveReceiverModule("ordered_mod")?.apis?.map { it.name },
            )
            assertEquals(
                listOf("core_api"),
                firstView.resolveReceiverModule("core_only")?.apis?.map { it.name },
            )

            publishXMakeApis(
                XMakeApis(
                    installLayout = XMakeInstallLayout(
                        programDirectory = secondProgramDir.path,
                        moduleDirectories = listOf(secondModules.path),
                    ),
                ),
            )

            val secondView = file.importsAt(useSite)
            assertEquals(
                listOf("from_second"),
                secondView.resolveReceiverModule("ordered_mod")?.apis?.map { it.name },
            )
            assertNull(secondView.resolveReceiverModule("core_only"))
        } finally {
            root.deleteRecursively()
        }
    }

    fun testLayoutWithoutModuleDirectoriesFallsBackToItsOwnDirectories() {
        val root = Files.createTempDirectory("xmake-layout-fallback-").toFile()
        VfsRootAccess.allowRootAccess(testRootDisposable, root.absolutePath)
        try {
            val globalDir = File(root, "global")
            val globalModules = File(globalDir, "modules").apply { mkdirs() }
            val programDir = File(root, "program")
            val programModules = File(programDir, "modules").apply { mkdirs() }
            val coreImport = File(programDir, "core/sandbox/modules/import").apply { mkdirs() }
            publishXMakeApis(
                XMakeApis(
                    installLayout = XMakeInstallLayout(
                        programDirectory = programDir.path,
                        globalDirectory = globalDir.path,
                        moduleDirectories = emptyList(),
                    ),
                ),
            )

            assertEquals(
                listOf(
                    ModuleSearchFilesystemPaths.normalizePath(globalModules.path) to ModuleSearchRootSource.XMAKE_GLOBAL_MODULES,
                    ModuleSearchFilesystemPaths.normalizePath(programModules.path) to ModuleSearchRootSource.XMAKE_MODULES,
                    ModuleSearchFilesystemPaths.normalizePath(coreImport.path) to ModuleSearchRootSource.XMAKE_CORE_IMPORT_MODULES,
                ),
                XMakeModuleSearchStrategy(project).searchRoots().map { it.localPath to it.source },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    /** Finding the roots reads the disk, so they are found once per state of the catalog. */
    fun testTheRootsAreFoundOncePerStateOfTheCatalog() {
        val root = Files.createTempDirectory("xmake-roots-once-").toFile()
        try {
            val first = File(root, "first").apply { mkdirs() }
            val second = File(root, "second").apply { mkdirs() }
            var directoryReads = 0
            val directories = object : AbstractList<String>() {
                override val size = 1

                override fun get(index: Int): String {
                    if (index != 0) throw IndexOutOfBoundsException()
                    directoryReads++
                    return first.path
                }
            }
            publishXMakeApis(XMakeApis(installLayout = XMakeInstallLayout(moduleDirectories = directories)))

            val roots = XMakeModuleSearchStrategy(project).searchRoots()
            assertEquals(listOf(ModuleSearchFilesystemPaths.normalizePath(first.path)), roots.map { it.localPath })
            val readsAfterFirstSearch = directoryReads
            assertEquals(roots, XMakeModuleSearchStrategy(project).searchRoots())
            assertEquals("Unchanged installation directories were scanned again", readsAfterFirstSearch, directoryReads)

            publishXMakeApis(
                XMakeApis(installLayout = XMakeInstallLayout(moduleDirectories = listOf(first.path, second.path))),
            )
            val readAgain = XMakeModuleSearchStrategy(project).searchRoots()

            assertEquals(
                listOf(first, second).map { ModuleSearchFilesystemPaths.normalizePath(it.path) },
                readAgain.map { it.localPath },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    fun testUnavailableOrLayoutlessCatalogFallsBackToEnvironmentRoots() {
        val fallback = XMakeModuleSearchStrategy().searchRoots()
        val search = XMakeModuleSearchStrategy(project)

        fun checkFallback() {
            // A host with no Xmake has the same empty roots as a disabled fallback.
            assertSame(ModuleInstallation.HostFallback, XMakeModuleSearchEnvironment.installation(project))
            assertEquals(fallback, search.searchRoots())
        }

        val source = project.xmakeCatalogSource as FakeXMakeCatalogSource
        source.allowHostFallback = true
        val installation = publishInstallation("modules/installed.lua" to "function main() end")
        val modules = ModuleSearchFilesystemPaths.normalizePath(installation.resolve("modules").path)
        assertEquals(listOf(modules), search.searchRoots().map { it.localPath })

        publishXMakeApis(XMakeApis())
        checkFallback()

        project.registerOrReplaceServiceInstance(
            XMakeCatalogSource::class.java,
            FakeXMakeCatalogSource(allowHostFallback = true),
            testRootDisposable,
        )
        checkFallback()
    }

    fun testWslMappedModuleDirectoriesEnterSearchAndUnmappableOrSshRootsStaySilent() {
        val root = Files.createTempDirectory("xmake-wsl-roots-").toFile()
        VfsRootAccess.allowRootAccess(testRootDisposable, root.absolutePath)
        try {
            val mappedGlobal = File(root, "home/dev/.xmake/modules").apply { mkdirs() }
            val mappedProgram = File(root, "usr/local/share/xmake/modules").apply { mkdirs() }
            val mappedModule = File(mappedGlobal, "wsl_helper.lua").apply {
                writeText("function from_wsl() end")
            }
            assertNotNull(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(mappedModule))

            val distribution = object : WSLDistribution("Ubuntu") {
                override fun getWindowsPath(wslPath: String): String {
                    if (wslPath.startsWith("/unmappable")) error("cannot map")
                    return File(root, wslPath.removePrefix("/")).path
                }
            }
            val wslToolkit = Toolkit(
                name = "wsl-xmake",
                host = ToolkitHost.wsl(distribution),
                path = "/usr/local/bin/xmake",
            )
            val rawApis = XMakeApis(
                installLayout = XMakeInstallLayout(
                    programDirectory = "/usr/local/share/xmake",
                    globalDirectory = "/home/dev/.xmake",
                    moduleDirectories = listOf(
                        "/unmappable/modules",
                        "/missing/modules",
                        "/home/dev/.xmake/modules",
                        "/usr/local/share/xmake/modules",
                    ),
                ),
            )
            publishXMakeApis(rawApis.withLocalPaths(RemotePathMapper.forToolkit(wslToolkit, "", project)))

            assertEquals(
                listOf(
                    ModuleSearchFilesystemPaths.normalizePath(mappedGlobal.path) to ModuleSearchRootSource.XMAKE_GLOBAL_MODULES,
                    ModuleSearchFilesystemPaths.normalizePath(mappedProgram.path) to ModuleSearchRootSource.XMAKE_MODULES,
                ),
                XMakeModuleSearchStrategy(project).searchRoots().map { it.localPath to it.source },
            )

            code {
                """
                target("demo")
                    on_load(function (target)
                        import("wsl_helper")
                    end)
                target_end()
                """.trimIndent()
            }.imports {
                visibleModule("wsl_helper").exposesApis("from_wsl")
            }

            val sshToolkit = Toolkit(
                name = "ssh-xmake",
                host = ToolkitHost(ToolkitHostType.SSH, "dev@host:22"),
                path = "/usr/local/bin/xmake",
            )
            publishXMakeApis(
                rawApis.withLocalPaths(RemotePathMapper.forToolkit(sshToolkit, "/home/dev/project", project)),
            )

            assertTrue(XMakeModuleSearchStrategy(project).searchRoots().isEmpty())
            code {
                """
                target("demo")
                    on_load(function (target)
                        import("core.base.json")
                    end)
                target_end()
                """.trimIndent()
            }.imports {
                visibleName("json").isNotVisible()
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
