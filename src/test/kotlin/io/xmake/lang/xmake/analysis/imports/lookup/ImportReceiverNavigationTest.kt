package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import io.xmake.lang.XMakeTestCase

class ImportReceiverNavigationTest : XMakeTestCase() {

    fun testReceiverNavigatesToTheAddImportsCall() {
        val file = configureXMakeLua(
            """
            target("demo")
                add_imports("core.base.json")
                on_load(function (target)
                    ${caret}json.encode({})
                end)
            target_end()
            """.trimIndent()
        )

        val identifier = identifierAtCaret()

        val view = project.testImportLookup().viewAt(file, identifier)
        val module = view.resolveReceiverModule("json")

        assertEquals("core.base.json", module?.modulePathText)
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val declaration = view.receiverImportCall("json")
            assertTrue(declaration != null && declaration.isValid)
            assertEquals("""add_imports("core.base.json")""", declaration?.text)
        }
    }

    fun testDeclarationElementRequiresCallerReadAccess() {
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        )
        val view = project.testImportLookup().viewAt(file)
        assertNotNull(view.resolveReceiverModule("json"))

        val failure = ApplicationManager.getApplication().executeOnPooledThread<Throwable?> {
            runCatching { view.receiverImportCall("json") }.exceptionOrNull()
        }.get()

        assertTrue("raw declaration lookup must require caller read access", failure is AssertionError)
    }

    fun testSameViewNeverReturnsStaleDeclarationAfterImportReparse() {
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        )
        val lookup = project.testImportLookup()
        val view = lookup.viewAt(file)
        assertNotNull(view.resolveReceiverModule("json"))
        val oldDeclaration = ReadAction.computeBlocking<PsiElement, RuntimeException> {
            requireNotNull(view.receiverImportCall("json"))
        }
        val oldRange = ReadAction.computeBlocking<TextRange, RuntimeException> { oldDeclaration.textRange }
        val document = requireNotNull(PsiDocumentManager.getInstance(project).getDocument(file))

        WriteCommandAction.runWriteCommandAction(project) {
            document.deleteString(oldRange.startOffset, oldRange.endOffset)
        }
        PsiDocumentManager.getInstance(project).commitDocument(document)

        assertFalse(ReadAction.computeBlocking<Boolean, RuntimeException> { oldDeclaration.isValid })
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val sameViewDeclaration = view.receiverImportCall("json")
            assertNotSame(oldDeclaration, sameViewDeclaration)
            assertTrue(sameViewDeclaration == null || sameViewDeclaration.isValid)
        }

        WriteCommandAction.runWriteCommandAction(project) {
            document.insertString(
                oldRange.startOffset,
                "import(\"core.base.option\", {alias = \"json\"})",
            )
        }
        PsiDocumentManager.getInstance(project).commitDocument(document)

        val refreshedView = lookup.viewAt(file)
        assertEquals("core.base.option", refreshedView.resolveReceiverModule("json")?.modulePathText)
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val refreshedDeclaration = requireNotNull(refreshedView.receiverImportCall("json"))
            assertTrue(refreshedDeclaration.isValid)
            assertTrue(
                refreshedDeclaration.text.contains("core.base.option")
            )
        }
    }

    fun testDuplicateImportsNavigateToTheLatestVisibleCall() {
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    json.encode({})
                    import("core.base.json")
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        )

        val lookup = project.testImportLookup()
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val call = """import("core.base.json")"""
            val earlier = lookup.viewAt(file, file.findElementAt(file.text.indexOf("json.encode")))
            val later = lookup.viewAt(file, file.findElementAt(file.text.lastIndexOf("json.encode")))
            assertEquals("core.base.json", earlier.resolveReceiverModule("json")?.modulePathText)
            assertEquals("core.base.json", later.resolveReceiverModule("json")?.modulePathText)
            assertEquals(file.text.indexOf(call), earlier.receiverImportCall("json")?.textOffset)
            assertEquals(file.text.lastIndexOf(call), later.receiverImportCall("json")?.textOffset)
            assertEquals(1, later.importedModules.size)
        }
    }

    fun testConflictingAliasChangesResolutionAndNavigationOnlyAfterRebinding() {
        code {
            targetHook(
                body = """
                    import("core.base.json")
                    json.encode({})
                    import("core.base.option", {alias = "json"})
                    json.showmenu()
                """
            )
        }.editor {
            val uses = identifiers("json")
            val lookup = project.testImportLookup()
            val before = lookup.viewAt(xmakeFile, uses.first())
            val after = lookup.viewAt(xmakeFile, uses.last())
            assertEquals("core.base.json", before.resolveReceiverModule("json")?.modulePathText)
            assertEquals("core.base.option", after.resolveReceiverModule("json")?.modulePathText)
            assertEquals("""import("core.base.json")""", before.receiverImportCall("json")?.text)
            assertEquals("""import("core.base.option", {alias = "json"})""", after.receiverImportCall("json")?.text)
        }
    }

    fun testSameAliasWithDifferentRootDirsNavigatesToTheLaterImport() {
        code {
            file("mods/a/hello.lua", luaModule("from_a"))
            file("mods/b/hello.lua", luaModule("from_b"))
            targetHook(
                body = """
                    import("hello", {rootdir = "mods/a", alias = "h"})
                    import("hello", {rootdir = "mods/b", alias = "h"})
                """
            )
        }.editor {
            val view = project.testImportLookup().viewAt(xmakeFile)
            val modules = view.importedModules
            assertEquals(listOf(listOf("from_a"), listOf("from_b")), modules.map { module -> module.apis.map { it.name } })
            val receiver = requireNotNull(view.resolveReceiverModule("h"))
            assertEquals(listOf("from_b"), receiver.apis.map { it.name })
            assertEquals(modules.last().resolutionKey, receiver.resolutionKey)
            assertEquals("""import("hello", {rootdir = "mods/b", alias = "h"})""", view.receiverImportCall("h")?.text)
        }
    }

    fun testEquivalentRootDirSpellingsShareIdentity() {
        code {
            file("mods/a/hello.lua", luaModule("from_a"))
            targetHook(
                body = """
                    import("hello", {rootdir = "mods/a", alias = "h"})
                    import("hello", {rootdir = "./mods/a", alias = "h"})
                """
            )
        }.editor {
            val view = project.testImportLookup().viewAt(xmakeFile)
            val module = view.importedModules.single()
            assertEquals(listOf("from_a"), module.apis.map { it.name })
            val receiver = requireNotNull(view.resolveReceiverModule("h"))
            assertEquals(listOf("from_a"), receiver.apis.map { it.name })
            assertEquals(module.resolutionKey, receiver.resolutionKey)
            assertEquals("""import("hello", {rootdir = "./mods/a", alias = "h"})""", view.receiverImportCall("h")?.text)
        }
    }

    fun testEachAliasOfOneModuleNavigatesToItsOwnImportCall() {
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {alias = "first"})
                    import("core.base.json", {alias = "second"})
                end)
            target_end()
            """.trimIndent()
        )
        val view = project.testImportLookup().viewAt(file)

        ReadAction.computeBlocking<Unit, RuntimeException> {
            assertEquals("import(\"core.base.json\", {alias = \"first\"})", view.receiverImportCall("first")?.text)
            assertEquals("import(\"core.base.json\", {alias = \"second\"})", view.receiverImportCall("second")?.text)
        }
    }

    fun testImportAndInheritOfOneModuleBindDifferentNames() {
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    inherit("core.base.json")
                end)
            target_end()
            """.trimIndent()
        )
        val view = project.testImportLookup().viewAt(file)

        ReadAction.computeBlocking<Unit, RuntimeException> {
            assertEquals("import(\"core.base.json\")", view.receiverImportCall("json")?.text)
            assertEquals("inherit(\"core.base.json\")", view.receiverImportCall("_super")?.text)
        }
    }
}
