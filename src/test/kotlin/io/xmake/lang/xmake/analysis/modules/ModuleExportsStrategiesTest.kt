package io.xmake.lang.xmake.analysis.modules

import com.intellij.testFramework.LightVirtualFile
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ModuleExportsStrategiesTest : TestCase() {

    fun testIndexedStrategyKeepsTheExportsAndAppliesTheIndexedResolutionKey() {
        val expected = resolvedExports(
            modulePath = "core.base.json",
            apis = listOf(api("core.base.json.encode")),
        )
        var receivedPath: String? = null
        val strategy = IndexedModuleImport { modulePath ->
            receivedPath = modulePath
            expected
        }

        val result = requireNotNull(strategy.resolve(ImportBinding(ModulePath("core.base.json"))))

        assertEquals("core.base.json", receivedPath)
        assertEquals(expected.modulePathText, result.modulePathText)
        assertEquals(expected.apis, result.apis)
        assertEquals(expected.kind, result.kind)
        assertEquals("indexed|core.base.json", result.resolutionKey)
        assertNull(IndexedModuleImport { null }.resolve(ImportBinding(ModulePath("missing"))))
    }

    fun testNonLuaResolvedKindWinsThoughIndexedFactsExist() {
        val file = resolvedFile(ModuleFileKind.NATIVE_BINARY, ModuleFileSource.XMAKE)
        val strategy = ModuleFileImport(
            moduleFileLookup = ImportedModuleFileLookup { file },
            luaModules = LuaModuleReader { _, _ -> error("local extraction is not allowed") },
            indexedExportsLookup = IndexedModuleExportsLookup { modulePath ->
                resolvedExports(modulePath, apis = listOf(api("$modulePath.encode")))
            },
        )

        val result = requireNotNull(strategy.resolve(ImportBinding(ModulePath("native.bin"))))

        assertEquals(ImportedObjectKind.NATIVE_BINARY, result.kind)
        assertTrue(result.apis.isEmpty())
        assertEquals(
            "resolved|native.bin|${file.file.url}|NATIVE_BINARY|XMAKE|XMAKE_MODULES|nolocal=false",
            result.resolutionKey
        )
    }

    fun testDirectoryAndSharedNativeKindsRejectIndexedFacts() {
        listOf(
            ModuleFileKind.LUA_DIRECTORY to ImportedObjectKind.DIRECTORY,
            ModuleFileKind.NATIVE_SHARED to ImportedObjectKind.NATIVE_SHARED
        ).forEach { (fileKind, importedKind) ->
            val strategy = ModuleFileImport(
                moduleFileLookup = ImportedModuleFileLookup { resolvedFile(fileKind, ModuleFileSource.XMAKE) },
                luaModules = LuaModuleReader { _, _ ->
                    error("local extraction is not allowed")
                },
                indexedExportsLookup = IndexedModuleExportsLookup { modulePath ->
                    resolvedExports(modulePath, apis = listOf(api("$modulePath.encode")))
                },
            )

            val result = requireNotNull(strategy.resolve(ImportBinding(ModulePath("native.module"))))

            assertEquals(importedKind, result.kind)
            assertTrue(result.apis.isEmpty())
        }
    }

    fun testXmakeLuaModuleTakesTheFunctionsTheCatalogListsOverLocalValueAssignments() {
        val localValues = listOf(
            api("core.base.json.null"),
            api("core.base.json.purenull"),
        )
        val runtimeFunctions = listOf(
            api("core.base.json.encode"),
            api("core.base.json.mark_as_array"),
        )
        val strategy = ModuleFileImport(
            moduleFileLookup = ImportedModuleFileLookup { resolvedFile(ModuleFileKind.LUA_FILE, ModuleFileSource.XMAKE) },
            luaModules = LuaModuleReader { _, _ ->
                resolvedExports(modulePath = "core.base.json", apis = localValues)
            },
            indexedExportsLookup = IndexedModuleExportsLookup { modulePath ->
                if (modulePath == "core.base.json") {
                    resolvedExports(modulePath = modulePath, apis = runtimeFunctions)
                } else {
                    null
                }
            },
        )

        val result = requireNotNull(strategy.resolve(ImportBinding(ModulePath("core.base.json"))))

        assertEquals(runtimeFunctions, result.apis)
    }

    fun testLocalLuaModuleNeverConsultsIndexedFacts() {
        var consulted = false
        val strategy = ModuleFileImport(
            moduleFileLookup = ImportedModuleFileLookup { resolvedFile(ModuleFileKind.LUA_FILE, ModuleFileSource.LOCAL) },
            luaModules = LuaModuleReader { _, _ -> resolvedExports("local.module") },
            indexedExportsLookup = IndexedModuleExportsLookup { modulePath ->
                consulted = true
                resolvedExports(modulePath, apis = listOf(api("$modulePath.encode")))
            },
        )

        val result = requireNotNull(strategy.resolve(ImportBinding(ModulePath("local.module"))))

        assertFalse(consulted)
        assertTrue(result.apis.isEmpty())
    }

    fun testInterfaceFallbackReturnsACallable() {
        val parent = resolvedExports(
            modulePath = "core.base",
            apis = listOf(api("core.base.json")),
            declarations = listOf(PsiModuleExport.detached("json")),
        )
        val parentFile = resolvedFile(ModuleFileKind.LUA_FILE, ModuleFileSource.LOCAL)
        val strategy = ExportedMemberImport(
            moduleFileLookup = ImportedModuleFileLookup { binding ->
                if (binding.modulePath.value == "core.base") parentFile else null
            },
            indexedExportsLookup = IndexedModuleExportsLookup { modulePath ->
                if (modulePath == "core.base") parent else null
            },
            luaModules = LuaModuleReader { _, _ -> parent }
        )

        val result = requireNotNull(strategy.resolve(ImportBinding(ModulePath("core.base.json"))))

        assertEquals(ImportedObjectKind.CALLABLE, result.kind)
        assertEquals(
            "resolved|core.base.json|${parentFile.file.url}|LUA_FILE|LOCAL|XMAKE_MODULES|nolocal=false|json",
            result.resolutionKey
        )
    }

    fun testIndexedParentDoesNotProveAnInterfaceTheLocalParentLacks() {
        val localParent = resolvedExports(modulePath = "core.base")
        val indexedParent = resolvedExports(
            modulePath = "core.base",
            apis = listOf(api("core.base.json")),
        )
        val strategy = ExportedMemberImport(
            moduleFileLookup = ImportedModuleFileLookup { binding ->
                if (binding.modulePath.value == "core.base") resolvedFile(ModuleFileKind.LUA_FILE, ModuleFileSource.LOCAL) else null
            },
            indexedExportsLookup = IndexedModuleExportsLookup { modulePath ->
                if (modulePath == "core.base") indexedParent else null
            },
            luaModules = LuaModuleReader { _, _ -> localParent }
        )

        assertNull(strategy.resolve(ImportBinding(ModulePath("core.base.json"))))
    }

    private fun resolvedExports(
        modulePath: String,
        apis: List<ApiModel> = emptyList(),
        declarations: List<PsiModuleExport> = emptyList(),
    ): ModuleExports =
        ModuleExports(
            modulePathText = modulePath,
            apis = apis,
            memberDeclarations = declarations,
            kind = ImportedObjectKind.MODULE
        )

    private fun api(fullName: String): ApiModel =
        ApiModel(
            fullName = fullName,
            name = fullName.substringAfterLast('.'),
            type = ApiType.ScriptApi.ExtensionModuleApi(ModulePath(fullName.substringBeforeLast('.'))),
            availability = ApiAvailability.SCRIPT_ONLY
        )

    private fun resolvedFile(kind: ModuleFileKind, source: ModuleFileSource): ResolvedModuleFile =
        ResolvedModuleFile(
            file = LightVirtualFile("module.lua", io.xmake.lang.xmake.language.XMakeLanguage, ""),
            kind = kind,
            source = source,
            searchRootSource = ModuleSearchRootSource.XMAKE_MODULES
        )
}
