package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileTypes.FileTypes
import com.intellij.openapi.fileTypes.PlainTextLanguage
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightVirtualFile
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.catalog.api.ApiAvailability
import io.xmake.lang.xmake.catalog.api.ApiType
import io.xmake.lang.xmake.language.XMakeFileType
import io.xmake.lang.xmake.script.modules.ImportedObjectKind
import io.xmake.lang.xmake.script.modules.ModulePath

class LocalModuleExportsAssemblerTest : XMakeTestCase() {

    fun testPsiFilePathPreservesDeclarationAttachmentAndApiProjection() {
        val psiFile = myFixture.configureByText(
            XMakeFileType,
            """
            function greet()
            end
            """.trimIndent(),
        )

        val result = LuaModuleExports(project).extract(
            sandboxedModule(requireNotNull(psiFile.virtualFile)),
            "modules.hello",
        )

        assertLocalFunctionExport(result, "modules.hello", "greet")
        assertNotNull(result.memberDeclarations.single().resolveDeclarationElement())
    }

    fun testPlainTextFileUsesDocumentFallback() {
        val file = LightVirtualFile(
            "module.txt",
            PlainTextLanguage.INSTANCE,
            "function from_document()\nend",
        )

        val result = LuaModuleExports(project).extract(sandboxedModule(file), "modules.document")

        assertLocalFunctionExport(result, "modules.document", "from_document")
        val resolved = requireNotNull(result.memberDeclarations.single().resolveDeclarationElement())
        assertEquals(file, resolved.containingFile?.virtualFile)
    }

    fun testBinaryFileUsesInputStreamFallback() {
        val file = LightVirtualFile(
            "module.bin",
            FileTypes.UNKNOWN,
            "function from_stream()\nend",
        )
        assertNull(FileDocumentManager.getInstance().getDocument(file))

        val result = LuaModuleExports(project).extract(sandboxedModule(file), "modules.stream")

        assertLocalFunctionExport(result, "modules.stream", "from_stream")
    }

    fun testUnsavedDocumentTextWinsOverVirtualFileBytes() {
        val file = LightVirtualFile(
            "module.txt",
            PlainTextLanguage.INSTANCE,
            "function from_stream()\nend",
        )
        val assembler = LuaModuleExports(project)
        val module = sandboxedModule(file)
        assertLocalFunctionExport(assembler.extract(module, "modules.unsaved"), "modules.unsaved", "from_stream")
        val document = requireNotNull(FileDocumentManager.getInstance().getDocument(file))
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText("function from_document()\nend")
        }
        assertTrue(file.inputStream.bufferedReader().use { it.readText() }.contains("from_stream"))

        val result = assembler.extract(module, "modules.unsaved")

        assertLocalFunctionExport(result, "modules.unsaved", "from_document")
    }

    fun testSandboxOmitsReplacedGlobalsButCoreKeepsExplicitReturnKeys() {
        val file = myFixture.addFileToProject(
            "modules/ordinary.lua",
            """
            function hash() end
            function path() end
            function print() end
            function sha256() end
            function ordinary() end
            return { hash = hash, path = path, print = print }
            """.trimIndent(),
        ).virtualFile
        val reader = LuaModuleExports(project)
        val sandbox = sandboxedModule(file)
        val core = sandbox.copy(searchRootSource = ModuleSearchRootSource.XMAKE_CORE_IMPORT_MODULES)

        // hash.sha256 is builtin, but a global named sha256 is new to the sandbox.
        val publicFunctions = reader.extract(sandbox, "ordinary")
        assertEquals(setOf("sha256", "ordinary"), publicFunctions.apis.map { it.name }.toSet())
        assertEquals(setOf("sha256", "ordinary"), publicFunctions.memberDeclarations.map { it.name }.toSet())

        val returned = reader.extract(core, "ordinary")
        assertEquals(setOf("hash", "path", "print"), returned.apis.map { it.name }.toSet())
        assertEquals(setOf("hash", "path", "print"), returned.memberDeclarations.map { it.name }.toSet())
    }

    fun testCoreImportRootReadsOnlyReturnedTableMembers() {
        val file = moduleWithBothExportForms()

        val result = LuaModuleExports(project).extract(
            ResolvedModuleFile(file, ModuleFileKind.LUA_FILE, ModuleFileSource.LOCAL, ModuleSearchRootSource.XMAKE_CORE_IMPORT_MODULES),
            "core.imported",
        )

        assertLocalFunctionExport(result, "core.imported", "export")
    }

    fun testCorePipeLoadsOnlyTheReturnedTableFromTheInstallation() {
        installPipeModule()
        val module = requireNotNull(
            ImportModuleFileResolver.resolveModuleFile("core.base.pipe", LocalModuleSearch(null), project)
        )
        assertEquals(ModuleFileSource.XMAKE, module.source)
        assertEquals(ModuleSearchRootSource.XMAKE_CORE_IMPORT_MODULES, module.searchRootSource)
        val exported = LuaModuleExports(project).extract(module, "core.base.pipe")
        val names = setOf("open", "openpair", "EV_READ", "EV_WRITE", "EV_CONN")
        assertEquals(names, exported.memberDeclarations.map { it.name }.toSet())
        assertEquals(names, exported.apis.map { it.name }.toSet())
        for (member in exported.memberDeclarations) {
            val target = requireNotNull(member.resolveDeclarationElement())
            assertEquals(module.file, target.containingFile.virtualFile)
            assertEquals(member.name, member.declarationText)
        }
    }

    fun testCorePipeCompletionExcludesInstanceMethodsWithoutAnIndexedApi() {
        publishXMakeApis(recordedApis { apis ->
            apis.copy(scriptExtensionModuleApis = apis.scriptExtensionModuleApis.filterNot { it.startsWith("core.base.pipe.") })
        })
        installPipeModule()
        code {
            targetHook("test", body = """
                import("core.base.pipe")
                pipe.<caret>
            """.trimIndent())
        }.completion {
            shows("open", "openpair", "EV_READ")
            hides("connect", "wait", "read", "write", "close")
        }
    }

    // Reduced from Xmake's core/base/pipe.lua. The instance table is used to wrap opened pipes.
    private fun installPipeModule() {
        publishInstallation(
            "core/sandbox/modules/import/core/base/pipe.lua" to """
                local pipe = require("base/pipe")
                local sandbox_core_base_pipe = sandbox_core_base_pipe or {}
                local sandbox_core_base_pipe_instance = sandbox_core_base_pipe_instance or {}
                sandbox_core_base_pipe.EV_READ = pipe.EV_READ
                sandbox_core_base_pipe.EV_WRITE = pipe.EV_WRITE
                sandbox_core_base_pipe.EV_CONN = pipe.EV_CONN
                function sandbox_core_base_pipe_instance.wait(file) return file:_wait() end
                function sandbox_core_base_pipe_instance.connect(file) end
                function sandbox_core_base_pipe_instance.read(file) end
                function sandbox_core_base_pipe_instance.write(file) end
                function sandbox_core_base_pipe_instance.close(file) end
                function sandbox_core_base_pipe.open(name) return pipe.open(name) end
                function sandbox_core_base_pipe.openpair() return pipe.openpair() end
                return sandbox_core_base_pipe
            """.trimIndent()
        )
    }

    fun testOtherRootsReadSandboxedPublicFunctionsOnly() {
        val file = moduleWithBothExportForms()

        val result = LuaModuleExports(project).extract(
            ResolvedModuleFile(file, ModuleFileKind.LUA_FILE, ModuleFileSource.LOCAL, ModuleSearchRootSource.MODULE_DIRECTORY),
            "modules.imported",
        )

        assertLocalFunctionExport(result, "modules.imported", "public_helper")
    }

    private fun moduleWithBothExportForms(): VirtualFile =
        myFixture.addFileToProject(
            "module.lua",
            """
            local module = {}
            function module.export() end
            function public_helper() end
            function _private_helper() end
            return module
            """.trimIndent(),
        ).virtualFile

    private fun sandboxedModule(file: VirtualFile): ResolvedModuleFile =
        ResolvedModuleFile(file, ModuleFileKind.LUA_FILE, ModuleFileSource.LOCAL, ModuleSearchRootSource.SCRIPT_DIRECTORY)

    private fun assertLocalFunctionExport(
        result: ModuleExports,
        modulePath: String,
        name: String,
    ) {
        assertEquals(modulePath, result.modulePathText)
        assertEquals(ImportedObjectKind.MODULE, result.kind)
        assertEquals(listOf(name), result.memberDeclarations.map(PsiModuleExport::name))

        val api = result.apis.single()
        assertEquals("$modulePath.$name", api.fullName)
        assertEquals(name, api.name)
        assertEquals(ApiAvailability.SCRIPT_ONLY, api.availability)
        assertEquals(ApiType.ScriptApi.ExtensionModuleApi(ModulePath(modulePath)), api.type)
    }
}
