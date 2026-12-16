package io.xmake.lang.xmake.analysis.imports.lookup

import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.catalog.testProjectApiIndex
import io.xmake.lang.xmake.analysis.modules.findIndexedModuleExports

class ImportedModuleExportsTest : XMakeTestCase() {

    fun testReceiverExposesIndexedModuleApis() {
        val indexed = requireNotNull(project.testProjectApiIndex().findIndexedModuleExports("core.base.json"))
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
            val imported = requireNotNull(project.testImportLookup().findReceiverModule(xmakeFile, "hello_decl"))
            val declaration = imported.memberDeclarations.single()
            assertEquals("greet", declaration.name)
            assertEquals("greet", declaration.declarationText)
            val moduleFile = projectFile("modules/hello_decl.lua")
            assertEquals(moduleFile.text.indexOf("greet"), declaration.declarationOffset)
            assertEquals(moduleFile, declaration.resolveDeclarationElement()?.containingFile)
        }
    }
}
