package io.xmake.lang.xmake.analysis.modules

import com.intellij.testFramework.LightVirtualFile
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiModel
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.language.XMakeLanguage
import io.xmake.lang.xmake.script.environment.ImportBinding
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath
import junit.framework.TestCase

class ModuleExportResolverTest : TestCase() {

    fun testIndexedModuleWinsBeforeLookingForAParentMember() {
        val binding = ImportBinding(ModulePath("core.base.json"))
        val indexed = exports("core.base.json", apis = listOf(api("core.base.json.encode")))
        val lookups = mutableListOf<String>()
        val resolver = ModuleExportResolver(
            findModuleFile = {
                lookups += "file ${it.modulePath}"
                null
            },
            findIndexedExports = {
                lookups += "index $it"
                indexed
            },
            luaModules = unexpectedLuaRead,
        )

        val result = resolver.resolve(binding)

        assertEquals(listOf("file core.base.json", "index core.base.json"), lookups)
        assertEquals(indexed.copy(resolutionKey = "indexed|core.base.json"), result)
    }

    fun testMissingModuleChecksEachSourceOnceAndOnlyTriesTheImmediateParent() {
        val lookups = mutableListOf<String>()
        val resolver = ModuleExportResolver(
            findModuleFile = {
                lookups += "file ${it.modulePath}"
                null
            },
            findIndexedExports = {
                lookups += "index $it"
                null
            },
            luaModules = unexpectedLuaRead,
        )

        assertNull(resolver.resolve(ImportBinding(ModulePath("missing"))))
        assertEquals(listOf("file missing", "index missing"), lookups)

        lookups.clear()
        assertNull(resolver.resolve(ImportBinding(ModulePath("core.base.missing"))))
        assertEquals(listOf("file core.base.missing", "index core.base.missing", "file core.base"), lookups)
    }

    fun testDirectoryAndNativeModulesSkipBothIndexAndLuaExtraction() {
        val expectedKinds = listOf(
            ModuleFileKind.LUA_DIRECTORY to ImportedObjectKind.DIRECTORY,
            ModuleFileKind.NATIVE_BINARY to ImportedObjectKind.NATIVE_BINARY,
            ModuleFileKind.NATIVE_SHARED to ImportedObjectKind.NATIVE_SHARED,
        )
        for ((fileKind, importedKind) in expectedKinds) {
            val file = resolvedFile(fileKind, ModuleFileSource.XMAKE)
            val resolver = ModuleExportResolver(
                findModuleFile = { file },
                findIndexedExports = { error("Unexpected index lookup for $it") },
                luaModules = unexpectedLuaRead,
            )

            val result = requireNotNull(resolver.resolve(ImportBinding(ModulePath("native.bin"))))

            assertEquals(importedKind, result.kind)
            assertTrue(result.apis.isEmpty())
            assertEquals(
                "resolved|native.bin|${file.file.url}|${fileKind.name}|XMAKE|XMAKE_MODULES|nolocal=false",
                result.resolutionKey,
            )
        }
    }

    fun testLocalLuaFileKeepsItsOwnExportsEvenWhenEmpty() {
        val binding = ImportBinding(ModulePath("modules.demo"), rootDir = "vendor", noLocal = true)
        val file = resolvedFile(ModuleFileKind.LUA_FILE, ModuleFileSource.LOCAL)
        val source = exports("modules.demo")
        val resolver = ModuleExportResolver(
            findModuleFile = {
                assertSame(binding, it)
                file
            },
            findIndexedExports = { error("Unexpected index lookup for $it") },
            luaModules = { module, path ->
                assertSame(file, module)
                assertEquals("modules.demo", path)
                source
            },
        )

        val result = resolver.resolve(binding)

        val key = "resolved|modules.demo|${file.file.url}|LUA_FILE|LOCAL|XMAKE_MODULES|nolocal=true"
        assertEquals(source.copy(resolutionKey = key), result)
    }

    fun testXmakeLuaFileUsesRuntimeFunctionsAndKeepsSourceDeclarations() {
        val file = resolvedFile(ModuleFileKind.LUA_FILE, ModuleFileSource.XMAKE)
        val source = exports(
            "core.base.json",
            apis = listOf(api("core.base.json.null"), api("core.base.json.purenull")),
            declarations = listOf(PsiModuleExport.detached("encode")),
        )
        val runtimeFunctions = listOf(api("core.base.json.encode"), api("core.base.json.mark_as_array"))
        val resolver = ModuleExportResolver(
            findModuleFile = { file },
            findIndexedExports = { path ->
                assertEquals("core.base.json", path)
                exports(path, apis = runtimeFunctions)
            },
            luaModules = { _, _ -> source },
        )

        val result = requireNotNull(resolver.resolve(ImportBinding(ModulePath("core.base.json"))))

        assertEquals(runtimeFunctions, result.apis)
        assertEquals(source.memberDeclarations, result.memberDeclarations)
        assertEquals(
            "resolved|core.base.json|${file.file.url}|LUA_FILE|XMAKE|XMAKE_MODULES|nolocal=false",
            result.resolutionKey,
        )
    }

    fun testXmakeLuaFileKeepsSourceApisWhenIndexHasNoFunctions() {
        val file = resolvedFile(ModuleFileKind.LUA_FILE, ModuleFileSource.XMAKE)
        val source = exports("core.base.json", apis = listOf(api("core.base.json.encode")))
        for (indexed in listOf(null, exports("core.base.json"))) {
            val resolver = ModuleExportResolver(
                findModuleFile = { file },
                findIndexedExports = { indexed },
                luaModules = { _, _ -> source },
            )

            val result = requireNotNull(resolver.resolve(ImportBinding(ModulePath("core.base.json"))))

            assertEquals(source.apis, result.apis)
        }
    }

    fun testParentMemberLookupPreservesSearchOptionsAndVisitsEachPathOnce() {
        val binding = ImportBinding(
            modulePath = ModulePath("core.base.json"),
            receiverName = "json_api",
            rootDir = "vendor",
            noLocal = true,
            captureName = "captured_json",
        )
        val parentBinding = binding.copy(modulePath = ModulePath("core.base"))
        val parentFile = resolvedFile(ModuleFileKind.LUA_FILE, ModuleFileSource.LOCAL)
        val lookups = mutableListOf<String>()
        val resolver = ModuleExportResolver(
            findModuleFile = {
                lookups += "file ${it.modulePath}"
                if (it == parentBinding) parentFile else null
            },
            findIndexedExports = {
                lookups += "index $it"
                null
            },
            luaModules = { file, path ->
                assertSame(parentFile, file)
                assertEquals("core.base", path)
                exports(path, declarations = listOf(PsiModuleExport.detached("json")))
            },
        )

        val result = requireNotNull(resolver.resolve(binding))

        assertEquals(listOf("file core.base.json", "index core.base.json", "file core.base"), lookups)
        assertEquals("core.base.json", result.modulePathText)
        assertEquals(ImportedObjectKind.CALLABLE, result.kind)
        assertTrue(result.apis.isEmpty())
        assertEquals(
            "resolved|core.base.json|${parentFile.file.url}|LUA_FILE|LOCAL|XMAKE_MODULES|nolocal=true|json",
            result.resolutionKey,
        )
    }

    fun testParentApisWithoutAMatchingDeclarationCannotSupplyAMember() {
        val parentFile = resolvedFile(ModuleFileKind.LUA_FILE, ModuleFileSource.LOCAL)
        val parentApis = listOf(api("core.base.json"))
        val parents = listOf(
            exports("core.base"),
            exports("core.base", apis = parentApis, declarations = listOf(PsiModuleExport.detached("other"))),
        )
        for (parent in parents) {
            val resolver = ModuleExportResolver(
                findModuleFile = { if (it.modulePath.value == "core.base") parentFile else null },
                findIndexedExports = { if (it == "core.base") exports(it, apis = parentApis) else null },
                luaModules = { _, _ -> parent },
            )

            assertNull(resolver.resolve(ImportBinding(ModulePath("core.base.json"))))
        }
    }

    fun testInheritedImportChecksTheIndexButNeverFallsBackToAParentMember() {
        val binding = ImportBinding(ModulePath("core.base.json"), inheritsApis = true)
        val missing = binding.copy(modulePath = ModulePath("core.base.missing"))
        val indexed = exports("core.base.json")
        val searchedFiles = mutableListOf<ImportBinding>()
        val resolver = ModuleExportResolver(
            findModuleFile = {
                searchedFiles += it
                null
            },
            findIndexedExports = { if (it == "core.base.json") indexed else null },
            luaModules = unexpectedLuaRead,
        )

        assertEquals(indexed.copy(resolutionKey = "indexed|core.base.json"), resolver.resolve(binding))
        assertNull(resolver.resolve(missing))
        assertEquals(listOf(binding, missing), searchedFiles)
    }

    fun testDirectoryCannotSupplyAParentMember() {
        val directory = resolvedFile(ModuleFileKind.LUA_DIRECTORY, ModuleFileSource.LOCAL)
        val resolver = ModuleExportResolver(
            findModuleFile = { if (it.modulePath.value == "core.base") directory else null },
            findIndexedExports = { null },
            luaModules = unexpectedLuaRead,
        )

        assertNull(resolver.resolve(ImportBinding(ModulePath("core.base.json"))))
    }

    private val unexpectedLuaRead = LuaModuleReader { _, path -> error("Unexpected Lua read for $path") }

    private fun exports(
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
            file = LightVirtualFile("module.lua", XMakeLanguage, ""),
            kind = kind,
            source = source,
            searchRootSource = ModuleSearchRootSource.XMAKE_MODULES
        )
}
