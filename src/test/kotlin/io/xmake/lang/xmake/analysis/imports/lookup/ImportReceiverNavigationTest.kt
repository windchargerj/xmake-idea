package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.imports.importsAt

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

        val receiver = requireNotNull(file.importsAt(identifier).resolveReceiver("json"))
        assertEquals("core.base.json", receiver.modulePath.value)
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val declaration = receiver.declaration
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
        val view = file.importsAt()
        val receiver = requireNotNull(view.resolveReceiver("json"))

        val failure = ApplicationManager.getApplication().executeOnPooledThread<Throwable?> {
            runCatching { receiver.declaration }.exceptionOrNull()
        }.get()

        assertTrue("raw declaration lookup must require caller read access", failure is AssertionError)
    }

    fun testReceiverNeverReturnsStaleDeclarationAfterImportReparse() {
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
        val view = file.importsAt()
        val receiver = requireNotNull(view.resolveReceiver("json"))
        val oldDeclaration = ReadAction.computeBlocking<PsiElement, RuntimeException> {
            requireNotNull(receiver.declaration)
        }
        val oldRange = ReadAction.computeBlocking<TextRange, RuntimeException> { oldDeclaration.textRange }
        val document = requireNotNull(PsiDocumentManager.getInstance(project).getDocument(file))

        WriteCommandAction.runWriteCommandAction(project) {
            document.deleteString(oldRange.startOffset, oldRange.endOffset)
        }
        PsiDocumentManager.getInstance(project).commitDocument(document)

        assertFalse(ReadAction.computeBlocking<Boolean, RuntimeException> { oldDeclaration.isValid })
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val currentDeclaration = receiver.declaration
            assertNotSame(oldDeclaration, currentDeclaration)
            assertTrue(currentDeclaration == null || currentDeclaration.isValid)
        }

        WriteCommandAction.runWriteCommandAction(project) {
            document.insertString(
                oldRange.startOffset,
                "import(\"core.base.option\", {alias = \"json\"})",
            )
        }
        PsiDocumentManager.getInstance(project).commitDocument(document)

        val refreshed = requireNotNull(file.importsAt().resolveReceiver("json"))
        assertEquals("core.base.option", refreshed.modulePath.value)
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val refreshedDeclaration = requireNotNull(refreshed.declaration)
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

        ReadAction.computeBlocking<Unit, RuntimeException> {
            val call = """import("core.base.json")"""
            val earlier = file.importsAt(file.findElementAt(file.text.indexOf("json.encode")))
            val later = file.importsAt(file.findElementAt(file.text.lastIndexOf("json.encode")))
            val first = requireNotNull(earlier.resolveReceiver("json"))
            val second = requireNotNull(later.resolveReceiver("json"))
            assertEquals("core.base.json", first.modulePath.value)
            assertEquals(first.modulePath, second.modulePath)
            assertEquals(file.text.indexOf(call), first.declaration?.textOffset)
            assertEquals(file.text.lastIndexOf(call), second.declaration?.textOffset)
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
            val before = requireNotNull(xmakeFile.importsAt(uses.first()).resolveReceiver("json"))
            val after = requireNotNull(xmakeFile.importsAt(uses.last()).resolveReceiver("json"))
            assertEquals("core.base.json", before.modulePath.value)
            assertEquals("core.base.option", after.modulePath.value)
            assertEquals("""import("core.base.json")""", before.declaration?.text)
            assertEquals("""import("core.base.option", {alias = "json"})""", after.declaration?.text)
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
            val view = xmakeFile.importsAt()
            val modules = view.importedModules
            assertEquals(listOf(listOf("from_a"), listOf("from_b")), modules.map { module -> module.apis.map { it.name } })
            val receiver = requireNotNull(view.resolveReceiverModule("h"))
            assertEquals(listOf("from_b"), receiver.apis.map { it.name })
            assertEquals(modules.last().resolutionKey, receiver.resolutionKey)
            assertEquals("""import("hello", {rootdir = "mods/b", alias = "h"})""", view.resolveReceiver("h")?.declaration?.text)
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
            val view = xmakeFile.importsAt()
            val module = view.importedModules.single()
            assertEquals(listOf("from_a"), module.apis.map { it.name })
            val receiver = requireNotNull(view.resolveReceiverModule("h"))
            assertEquals(listOf("from_a"), receiver.apis.map { it.name })
            assertEquals(module.resolutionKey, receiver.resolutionKey)
            assertEquals("""import("hello", {rootdir = "./mods/a", alias = "h"})""", view.resolveReceiver("h")?.declaration?.text)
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
        val view = file.importsAt()

        ReadAction.computeBlocking<Unit, RuntimeException> {
            assertEquals("import(\"core.base.json\", {alias = \"first\"})", view.resolveReceiver("first")?.declaration?.text)
            assertEquals("import(\"core.base.json\", {alias = \"second\"})", view.resolveReceiver("second")?.declaration?.text)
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
        val view = file.importsAt()

        ReadAction.computeBlocking<Unit, RuntimeException> {
            assertEquals("import(\"core.base.json\")", view.resolveReceiver("json")?.declaration?.text)
            assertEquals("inherit(\"core.base.json\")", view.resolveReceiver("_super")?.declaration?.text)
        }
    }
}
