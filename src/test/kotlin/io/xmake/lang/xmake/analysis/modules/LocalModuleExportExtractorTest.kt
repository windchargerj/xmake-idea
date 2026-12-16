package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileTypes.PlainTextLanguage
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import com.intellij.testFramework.LightVirtualFile
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.dialect.LuaDialect
import io.xmake.lang.xmake.language.XMakeFileType
import io.xmake.lang.xmake.language.luaDialect
import io.xmake.project.language.XMakeApis

class LocalModuleExportExtractorTest : XMakeTestCase() {

    fun testRepeatedLookupsReflectSavedModuleEdits() {
        val moduleFile = myFixture.addFileToProject("modules/m.lua", "function exported()\nend").virtualFile
        fun names() = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(project, moduleFile).map { it.name }

        repeat(2) { assertEquals(listOf("exported"), names()) }

        WriteCommandAction.runWriteCommandAction(project) {
            VfsUtil.saveText(moduleFile, "function exported()\nend\nfunction added()\nend")
        }

        repeat(2) { assertEquals(listOf("exported", "added"), names()) }
    }

    fun testTextModuleExportsFollowDialectChangesWithoutEditingTheFile() {
        val text = "function exported() end\nlocal x <const> = 1\nreturn { member = x }"
        val file = LightVirtualFile("module.txt", PlainTextLanguage.INSTANCE, text)
        fun members() = LocalModuleExportExtractor.extractReturnedTableFacts(project, file).map { it.name }
        fun functions() = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(project, file).map { it.name }

        assertEquals(listOf("member"), members())
        assertEquals(listOf("exported"), functions())
        project.luaDialect.fix(LuaDialect.LUAJIT)
        assertTrue(members().isEmpty())
        assertEquals(listOf("exported"), functions())
        project.luaDialect.fix(LuaDialect.LUA_5_5)
        assertEquals(listOf("member"), members())
    }

    fun testUnrelatedEditsPreserveExportsAndNavigation() {
        val file = configureEditableModule("function exported() end")
        fun assertExport() {
            val export = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file).single()
            assertEquals("exported", export.name)
            val declaration = requireNotNull(export.resolveDeclarationElement())
            assertEquals(file.virtualFile, declaration.containingFile.virtualFile)
            assertEquals(file.text.indexOf("exported"), declaration.textOffset)
        }

        assertExport()
        myFixture.addFileToProject("xmake.lua", "target(\"demo\")\n")
        assertExport()
    }

    fun testKeepsLoopAndRepeatBlocksBalancedUsingPsi() {
        val file = configureModule(
            """
            for _, value in ipairs(values) do
                function hidden_for()
                end
            end
            function after_for()
            end

            while cond do
                function hidden_while()
                end
            end
            function after_while()
            end

            repeat
                function hidden_repeat()
                end
            until done
            function after_repeat()
            end

            do
                function hidden_do()
                end
            end
            function after_do()
            end
            """.trimIndent()
        )
        val exported = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file).map { it.name }

        assertEquals(listOf("after_for", "after_while", "after_repeat", "after_do"), exported)
    }

    fun testIgnoresFunctionLikeTextInsideCommentsAndStrings() {
        val exported = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(
            project,
            """
            -- function fake_comment()
            local text = "function fake_string() end"
            function real_api()
            end
            """.trimIndent()
        ).map { it.name }

        assertEquals(listOf("real_api"), exported)
    }

    fun testIgnoresScriptBuiltinFunctionOverrides() {
        val file = configureModule(
            """
            function print()
            end

            function import()
            end

            function greet()
            end
            """.trimIndent()
        )

        val exported = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file).map { it.name }

        // `xmake show -l apis` lists `print` and `import` under script_builtin_apis; sandbox:module()
        // also ignores names that existed in the public scope before the module script ran.
        assertEquals(listOf("greet"), exported)
    }

    fun testOnlyPreloadedModulesReserveNamesAcrossRuntimeChanges() {
        val script = """
            function tools() end
            function run() end
            function callable() end
            function description_only() end
        """.trimIndent()
        val file = configureModule(script)
        fun checkExports(vararg names: String) {
            val fromPsi = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file)
            val fromText = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(project, script)
            assertEquals(names.toSet(), fromPsi.map { it.name }.toSet())
            assertEquals(names.toSet(), fromText.map { it.name }.toSet())
        }

        val runtime = XMakeApis(
            scriptExtensionModuleApis = listOf("tools.run"),
            scriptCallableModuleApis = listOf("callable"),
            descriptionBuiltinModuleApis = listOf("description_only.run"),
        )
        publishXMakeApis(runtime)
        checkExports("tools", "run", "callable", "description_only")

        publishXMakeApis(runtime.copy(scriptBuiltinModuleApis = listOf("tools.run")))
        checkExports("run", "callable", "description_only")

        publishXMakeApis(runtime)
        checkExports("tools", "run", "callable", "description_only")
    }

    fun testIgnoresTopLevelUnderscorePrivateExports() {
        val file = configureModule(
            """
            _private = function()
            end

            function _hidden()
            end

            _dynamic = make_api()

            function public_api()
            end
            """.trimIndent()
        )

        assertEquals(
            listOf("public_api"),
            LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file).map { it.name }
        )
    }

    fun testExtractsDeclarationBackedTopLevelExportsFromPsi() {
        val file = configureModule(
            """
            function public_api()
            end
            """.trimIndent()
        )

        val exports = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file)

        assertEquals(listOf("public_api"), exports.map { it.name })
        assertNotNull(exports.single().declarationOffset)
        assertEquals("public_api", exports.single().declarationText)
    }

    /** xmake loads the modules of its core directory without a sandbox, so each is the table its
     *  script returns (`core/sandbox/modules/import/core/base/json.lua`). */
    fun testExtractsTheReturnedTableMembersOfAModuleLoadedWithoutASandbox() {
        val file = configureModule(
            """
            local core_base_json = core_base_json or {}
            function core_base_json.decode(jsonstr)
            end
            function core_base_json.encode(value)
            end
            core_base_json.null = make_null()

            function unrelated_public()
            end
            return core_base_json
            """.trimIndent()
        )

        val exports = LocalModuleExportExtractor.extractReturnedTableFacts(file)

        assertEquals(
            setOf("decode", "encode", "null"),
            exports.map { it.name }.toSet(),
        )
    }

    /** The same script in a sandbox exports its public functions alone: xmake drops its `return`
     *  value, so the local table and its members stay inside the script
     *  (`core/sandbox/sandbox.lua`, `sandbox:module`). */
    fun testASandboxedModuleKeepsItsLocalTableToItself() {
        val file = configureModule(
            """
            local core_base_json = core_base_json or {}
            function core_base_json.decode(jsonstr)
            end
            core_base_json.null = make_null()

            function unrelated_public()
            end
            return core_base_json
            """.trimIndent()
        )

        assertEquals(
            listOf("unrelated_public"),
            LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file).map { it.name },
        )
    }

    fun testReturnedTableMembersFromTextParse() {
        val script =
            """
            local core_base_json = {}
            function core_base_json.loadfile(filepath)
            end
            return core_base_json
            """.trimIndent()

        assertEquals(
            listOf("loadfile"),
            LocalModuleExportExtractor.extractReturnedTableFacts(project, script).map { it.name },
        )
        assertTrue(
            LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(project, script).isEmpty()
        )
    }

    fun testReturnedTableIgnoresNestedAndPrivateMembers() {
        val file = configureModule(
            """
            local m = {}
            function m._private()
            end
            function m.sub.nested()
            end
            function m.public_api()
            end
            return m
            """.trimIndent()
        )

        assertEquals(
            listOf("public_api"),
            LocalModuleExportExtractor.extractReturnedTableFacts(file).map { it.name },
        )
    }

    fun testChangingOnlyTheReturnSwitchesTheExportedTableInTheEditor() {
        val script = """
            local a, b = {}, {}
            function a.first() return b end
            function b.second() return a end
        """.trimIndent()
        val file = configureEditableModule("$script\nreturn a")
        assertEquals("first", LocalModuleExportExtractor.extractReturnedTableFacts(file).single().name)

        replaceEditableModuleText("$script\nreturn (b); -- selected")
        val member = LocalModuleExportExtractor.extractReturnedTableFacts(myFixture.file).single()
        assertEquals("second", member.name)
        assertEquals("second", member.resolveDeclarationElement()?.text)

        replaceEditableModuleText(script)
        assertEmpty(LocalModuleExportExtractor.extractReturnedTableFacts(myFixture.file))
    }

    fun testTextOverloadsReturnDetachedDeclarations() {
        val declarations = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(
            project,
            """
            function text_api()
            end
            """.trimIndent()
        )

        assertEquals(listOf("text_api"), declarations.map { it.name })
        assertNotNull(declarations.single().declarationOffset)
        assertEquals("text_api", declarations.single().declarationText)
        assertNull(declarations.single().resolveDeclarationElement())
    }

    fun testAttachedDeclarationStopsResolvingAfterRename() {
        val file = configureEditableModule(
            """
            function public_api()
            end
            """.trimIndent()
        )
        val virtualFile = requireNotNull(file.virtualFile)
        val export = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file)
            .single()
            .attachSourceFile(project, virtualFile)
        assertEquals("public_api", export.resolveDeclarationElement()?.text)

        replaceEditableModuleText(
            """
            function renamed_api()
            end
            """.trimIndent()
        )

        assertNull(export.resolveDeclarationElement())
    }

    fun testDeclarationElementResolvesViaPsiManagerWhenSmartPointersAreDetached() {
        val file = configureEditableModule(
            """
            function public_api()
            end
            """.trimIndent()
        )
        val virtualFile = requireNotNull(file.virtualFile)
        val export = PsiModuleExport.detached(
            name = "public_api",
            declarationOffset = file.text.indexOf("public_api"),
            declarationText = "public_api"
        ).attachSourceFile(project, virtualFile)

        assertEquals("public_api", export.resolveDeclarationElement()?.text)
    }

    fun testDoesNotExtractDottedInterfaceDeclarationsAsModuleExports() {
        val file = configureModule(
            """
            json = {}

            if cond then
                function json.hidden()
                end
            end

            function json.encode()
            end

            function public_api()
            end
            """.trimIndent()
        )

        val exports = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file)

        // Official source: xmake/core/sandbox/sandbox.lua sandbox:module() exports only new
        // top-level public functions from the module public scope, not `iface.member` functions.
        assertEquals(listOf("public_api"), exports.map { it.name })
        assertNotNull(exports.single().declarationOffset)
        assertEquals("public_api", exports.single().declarationText)
    }

    fun testExtractsTopLevelFunctionValuedAssignmentsAsExports() {
        val file = configureModule(
            """
            assigned = function()
            end

            function declared()
            end
            """.trimIndent()
        )

        val exports = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file)

        assertEquals(listOf("assigned", "declared"), exports.map { it.name })
    }

    fun testTextParseKeepsDeclarationsAndLeavesDynamicAssignmentsOut() {
        val exports = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(
            project,
            """
            assigned = make_api()

            function declared()
            end
            """.trimIndent()
        )

        assertEquals(listOf("declared"), exports.map { it.name })
    }

    fun testPsiFileExtractionSlicesInvalidateTogether() {
        val file = configureEditableModule(
            """
            local m = {}
            function m.old_member() end
            function first() end
            return m
            """.trimIndent()
        )
        assertEquals(listOf("first"), LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file).map { it.name })
        assertEquals(listOf("old_member"), LocalModuleExportExtractor.extractReturnedTableFacts(file).map { it.name })

        replaceEditableModuleText(
            """
            local m = {}
            function m.new_member() end
            function first() end
            function added() end
            second = make_api()
            return m
            """.trimIndent()
        )
        val changedFile = myFixture.file
        assertEquals(
            listOf("first", "added"),
            LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(changedFile).map { it.name },
        )
        assertEquals(listOf("new_member"), LocalModuleExportExtractor.extractReturnedTableFacts(changedFile).map { it.name })
    }

    fun testPsiFileExtractionInvalidatesAfterApiReload() {
        val file = configureEditableModule(
            """
            function dynamic_builtin()
            end

            function public_api()
            end
            """.trimIndent()
        )

        assertEquals(
            listOf("dynamic_builtin", "public_api"),
            LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file).map { it.name }
        )

        publishXMakeApis(XMakeApis(
            scriptBuiltinApis = listOf("dynamic_builtin")
        ))

        assertEquals(
            listOf("public_api"),
            LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(myFixture.file).map { it.name }
        )
    }

    private fun configureModule(text: String): PsiFile =
        PsiFileFactory.getInstance(project).createFileFromText("module.lua", XMakeFileType, text)

    private fun configureEditableModule(text: String): PsiFile =
        myFixture.configureByText(XMakeFileType, text)

    private fun replaceEditableModuleText(text: String) {
        val document = myFixture.editor.document
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(text)
        }
        PsiDocumentManager.getInstance(project).commitDocument(document)
    }
}
