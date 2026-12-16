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

    fun testIndexedModuleTakesPrecedenceOverAParentMember() {
        val binding = ImportBinding(ModulePath("core.base.json"))
        val indexed = exports("core.base.json", apis = listOf(api("core.base.json.encode")))
        val resolver = ModuleExportResolver(
            findModuleFile = {
                check(it.modulePath == binding.modulePath) { "Unexpected parent search for ${it.modulePath}" }
                null
            },
            findIndexedExports = { path -> indexed.takeIf { path == it.modulePathText } },
            luaModules = unexpectedLuaRead,
        )

        val result = requireNotNull(resolver.resolve(binding))

        assertEquals(indexed.modulePathText, result.modulePathText)
        assertEquals(ImportedObjectKind.MODULE, result.kind)
        assertEquals(indexed.apis, result.apis)
        assertTrue(result.memberDeclarations.isEmpty())
    }

    fun testMissingModuleDoesNotRepeatSearchesOrScanAncestors() {
        for (path in listOf("missing", "core.base.missing")) {
            val parent = path.substringBeforeLast('.', "")
            val searchedFiles = mutableSetOf<String>()
            var indexReads = 0
            val resolver = ModuleExportResolver(
                findModuleFile = { binding ->
                    val candidate = binding.modulePath.value
                    check(candidate == path || (parent.isNotEmpty() && candidate == parent)) {
                        "Unexpected search for $candidate while resolving $path"
                    }
                    check(searchedFiles.add(candidate)) { "Repeated file search for $candidate" }
                    null
                },
                findIndexedExports = {
                    check(it == path) { "Unexpected index lookup for $it" }
                    indexReads++
                    null
                },
                luaModules = unexpectedLuaRead,
            )

            assertNull(resolver.resolve(ImportBinding(ModulePath(path))))
            assertTrue("Repeated index lookup for $path", indexReads <= 1)
        }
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
            assertEquals("native.bin", result.modulePathText)
            assertTrue(result.memberDeclarations.isEmpty())
        }
    }

    fun testLocalLuaFileKeepsItsOwnExportsEvenWhenEmpty() {
        val binding = ImportBinding(ModulePath("modules.demo"), rootDir = "vendor", noLocal = true)
        val file = resolvedFile(ModuleFileKind.LUA_FILE, ModuleFileSource.LOCAL)
        val source = exports("modules.demo")
        val resolver = ModuleExportResolver(
            findModuleFile = {
                assertEquals(binding, it)
                file
            },
            findIndexedExports = { error("Unexpected index lookup for $it") },
            luaModules = { module, path ->
                assertEquals(file, module)
                assertEquals("modules.demo", path)
                source
            },
        )

        val result = requireNotNull(resolver.resolve(binding))

        assertEquals(source.modulePathText, result.modulePathText)
        assertEquals(source.kind, result.kind)
        assertTrue(result.apis.isEmpty())
        assertTrue(result.memberDeclarations.isEmpty())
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

    fun testParentMemberLookupKeepsSearchOptionsAndAvoidsRepeatedFileReads() {
        val binding = ImportBinding(
            modulePath = ModulePath("core.base.json"),
            receiverName = "json_api",
            rootDir = "vendor",
            noLocal = true,
            captureName = "captured_json",
        )
        val parentBinding = binding.copy(modulePath = ModulePath("core.base"))
        val parentFile = resolvedFile(ModuleFileKind.LUA_FILE, ModuleFileSource.LOCAL)
        val searchedPaths = mutableSetOf<ModulePath>()
        var indexReads = 0
        var parentReads = 0
        val resolver = ModuleExportResolver(
            findModuleFile = { candidate ->
                assertTrue("Repeated file search for ${candidate.modulePath}", searchedPaths.add(candidate.modulePath))
                if (candidate == parentBinding) parentFile else null
            },
            findIndexedExports = {
                indexReads++
                null
            },
            luaModules = { file, path ->
                parentReads++
                assertEquals(parentFile, file)
                assertEquals("core.base", path)
                exports(path, declarations = listOf(PsiModuleExport.detached("json")))
            },
        )

        val result = requireNotNull(resolver.resolve(binding))

        assertTrue("Unexpected file searches: $searchedPaths", searchedPaths.all {
            it == binding.modulePath || it == parentBinding.modulePath
        })
        assertEquals("Parent Lua export reads", 1, parentReads)
        assertTrue("Repeated index lookup", indexReads <= 1)
        assertEquals("core.base.json", result.modulePathText)
        assertEquals(ImportedObjectKind.CALLABLE, result.kind)
        assertTrue(result.apis.isEmpty())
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
        val indexed = exports("core.base.json", apis = listOf(api("core.base.json.encode")))
        val resolver = ModuleExportResolver(
            findModuleFile = {
                check(it.modulePath != ModulePath("core.base")) { "Inherited imports cannot use parent members" }
                null
            },
            findIndexedExports = { if (it == "core.base.json") indexed else null },
            luaModules = unexpectedLuaRead,
        )

        val result = requireNotNull(resolver.resolve(binding))
        assertEquals(indexed.modulePathText, result.modulePathText)
        assertEquals(indexed.kind, result.kind)
        assertEquals(indexed.apis, result.apis)
        assertTrue(result.memberDeclarations.isEmpty())
        assertNull(resolver.resolve(missing))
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
