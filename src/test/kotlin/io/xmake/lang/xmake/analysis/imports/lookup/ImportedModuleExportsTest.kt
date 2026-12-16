package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.codeInsight.lookup.LookupManager
import com.intellij.openapi.command.WriteCommandAction
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.imports.importsAt
import io.xmake.lang.xmake.analysis.modules.findIndexedModuleExports
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import io.xmake.lang.xmake.ide.reference.ReferenceDeclarationResolver

class ImportedModuleExportsTest : XMakeTestCase() {

    fun testReceiverExposesIndexedModuleApis() {
        val indexed = requireNotNull(project.xmakeAnalysis.catalog.findIndexedModuleExports("core.base.json"))
        assertEquals("core.base.json", indexed.modulePathText)

        code {
            targetHook(
                body = """
                    import("core.base.json")
                    ${caret}json.encode({})
                """
            )
        }.atCaret().imports {
            importsExactly("core.base.json")
                .visibleName("json").fromImport("core.base.json")
            assertEquals(indexed.apis, rawImportedModuleView("json").apis)
        }
    }

    fun testLocalModuleShadowsCatalogUntilDeletedWithoutEditingTheImporter() {
        // Only the catalog supplies core.base.json until the project adds its own file.
        publishInstallation()
        code {
            targetHook(body = """
                import("core.base.json")
                json.<caret>encode({})
                json.decode("{}")
            """)
        }.editor {
            val caller = editor
            val originalText = caller.document.text
            val decodeOffset = identifiers("decode").single().textOffset

            fun resolveDecode() = requireNotNull(file.findReferenceAt(decodeOffset)).resolve()

            fun members() = completeBasic().also {
                LookupManager.getInstance(project).hideActiveLookup()
                assertSame(caller, editor)
                assertEquals(originalText, editor.document.text)
            }

            fun assertCatalogMembers() {
                reference {
                    assertEquals("core.base.json.encode", ReferenceDeclarationResolver.syntheticApiFullName(resolves()))
                }
                assertEquals("core.base.json.decode", ReferenceDeclarationResolver.syntheticApiFullName(resolveDecode()))
                members().shows("encode", "decode").hides("custom")
            }

            assertCatalogMembers()

            val local = addLuaModule("core/base/json.lua", "encode", "custom")
            reference {
                val target = resolves().navigationElement
                assertEquals(local.virtualFile, target.containingFile.virtualFile)
                // In a plain-text Lua file the declaration leaf can span the whole file.
                val declaration = requireNotNull(local.findElementAt(local.text.indexOf("encode")))
                assertEquals(declaration.textOffset, target.textOffset)
            }
            assertNull(resolveDecode())
            members().shows("encode", "custom").hides("decode", "loadfile")

            WriteCommandAction.runWriteCommandAction(project) { local.delete() }
            assertFalse(local.isValid)
            assertCatalogMembers()
        }
    }

    fun testLocalModuleExportsNavigateToSourceDeclarations() {
        code {
            file("modules/hello_decl.lua", luaModule("greet"))
            targetHook(
                body = """
                    import("modules.hello_decl")
                    hello_decl.greet()
                """
            )
        }.editor {
            val imported = requireNotNull(xmakeFile.importsAt().resolveReceiverModule("hello_decl"))
            val declaration = imported.memberDeclarations.single()
            assertEquals("greet", declaration.name)
            assertEquals("greet", declaration.declarationText)
            val moduleFile = projectFile("modules/hello_decl.lua")
            assertEquals(moduleFile.text.indexOf("greet"), declaration.declarationOffset)
            assertEquals(moduleFile, declaration.resolveDeclarationElement()?.containingFile)
        }
    }
}
