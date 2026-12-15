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

        val result = LocalModuleExportsAssembler(project).extract(
            sandboxedModule(requireNotNull(psiFile.virtualFile)),
            "modules.hello",
        )

        assertLocalFunctionExport(result, "modules.hello", "greet")
        assertNotNull(result.declarations.single().resolveDeclarationElement())
    }

    fun testPlainTextFileUsesDocumentFallback() {
        val file = LightVirtualFile(
            "module.txt",
            PlainTextLanguage.INSTANCE,
            "function from_document()\nend",
        )

        val result = LocalModuleExportsAssembler(project).extract(sandboxedModule(file), "modules.document")

        assertLocalFunctionExport(result, "modules.document", "from_document")
        val resolved = requireNotNull(result.declarations.single().resolveDeclarationElement())
        assertEquals(file, resolved.containingFile?.virtualFile)
    }

    fun testBinaryFileUsesInputStreamFallback() {
        val file = LightVirtualFile(
            "module.bin",
            FileTypes.UNKNOWN,
            "function from_stream()\nend",
        )
        assertNull(FileDocumentManager.getInstance().getDocument(file))

        val result = LocalModuleExportsAssembler(project).extract(sandboxedModule(file), "modules.stream")

        assertLocalFunctionExport(result, "modules.stream", "from_stream")
    }

    fun testUnsavedDocumentTextWinsOverVirtualFileBytes() {
        val file = LightVirtualFile(
            "module.txt",
            PlainTextLanguage.INSTANCE,
            "function from_stream()\nend",
        )
        val document = requireNotNull(FileDocumentManager.getInstance().getDocument(file))
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText("function from_document()\nend")
        }
        assertTrue(file.inputStream.bufferedReader().use { it.readText() }.contains("from_stream"))

        val result = LocalModuleExportsAssembler(project).extract(sandboxedModule(file), "modules.unsaved")

        assertLocalFunctionExport(result, "modules.unsaved", "from_document")
    }

    private fun sandboxedModule(file: VirtualFile): ResolvedModuleFile =
        ResolvedModuleFile(file, ModuleFileKind.LUA_FILE, ModuleFileSource.LOCAL, ModuleSearchRootSource.SCRIPT_DIRECTORY)

    private fun assertLocalFunctionExport(
        result: ResolvedImportedModuleExports,
        modulePath: String,
        name: String,
    ) {
        assertEquals(modulePath, result.identifier)
        assertEquals(ImportedObjectKind.MODULE, result.kind)
        assertEquals(listOf(name), result.declarations.map(PsiModuleExport::name))

        val api = result.apis.single()
        assertEquals("$modulePath.$name", api.fullName)
        assertEquals(name, api.name)
        assertEquals(ApiAvailability.SCRIPT_ONLY, api.availability)
        assertEquals(ApiType.ScriptApi.ExtensionModuleApi(ModulePath(modulePath)), api.type)
    }
}
