package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import io.xmake.lang.XMakeTestCase

/**
 * Receiver binding-destination coverage exposed through the import lookup surface.
 */
class ImportBindingDestinationLookupTest : XMakeTestCase() {

    fun testImportLookupReturnsAddImportsBindingDestinationOrigin() {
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
        val binding = view.resolveReceiverName("json")?.primary

        assertEquals("core.base.json", binding?.module?.modulePathText)
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val declaration = view.importCallOf(requireNotNull(binding))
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
        val destination = requireNotNull(view.resolveReceiverName("json")).primary

        val failure = ApplicationManager.getApplication().executeOnPooledThread<Throwable?> {
            runCatching { view.importCallOf(destination) }.exceptionOrNull()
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
        val destination = requireNotNull(view.resolveReceiverName("json")).primary
        val oldDeclaration = ReadAction.computeBlocking<PsiElement, RuntimeException> {
            requireNotNull(view.importCallOf(destination))
        }
        val oldRange = ReadAction.computeBlocking<TextRange, RuntimeException> { oldDeclaration.textRange }
        val document = requireNotNull(PsiDocumentManager.getInstance(project).getDocument(file))

        WriteCommandAction.runWriteCommandAction(project) {
            document.deleteString(oldRange.startOffset, oldRange.endOffset)
        }
        PsiDocumentManager.getInstance(project).commitDocument(document)

        assertFalse(ReadAction.computeBlocking<Boolean, RuntimeException> { oldDeclaration.isValid })
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val sameViewDeclaration = view.importCallOf(destination)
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
        val refreshedDestination = requireNotNull(refreshedView.resolveReceiverName("json")).primary
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val refreshedDeclaration = requireNotNull(refreshedView.importCallOf(refreshedDestination))
            assertTrue(refreshedDeclaration.isValid)
            assertTrue(
                refreshedDeclaration.text.contains("core.base.option")
            )
        }
    }

    fun testResolveBindingDestinationUsesLatestVisibleDeclarationForDuplicateBinding() {
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    import("core.base.json")
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        )

        val view = project.testImportLookup().viewAt(file)
        val destinations = requireNotNull(view.resolveUnqualifiedName("json"))

        assertEquals("core.base.json", destinations.primary.module.modulePathText)
        assertEquals(1, destinations.shadowed.size)
        val earlier = destinations.shadowed.single()
        assertEquals("core.base.json", earlier.module.modulePathText)
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val call = """import("core.base.json")"""
            assertEquals(file.text.lastIndexOf(call), view.importCallOf(destinations.primary)?.textOffset)
            assertEquals(file.text.indexOf(call), view.importCallOf(earlier)?.textOffset)
        }
        assertTrue(destinations.conflicts.isEmpty())
    }

    fun testResolveBindingDestinationsKeepConflictingModulesForSameBoundName() {
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json")
                    import("core.base.option", {alias = "json"})
                    json.showmenu()
                end)
            target_end()
            """.trimIndent()
        )

        val view = project.testImportLookup().viewAt(file)
        listOf(
            requireNotNull(view.resolveReceiverName("json")),
            requireNotNull(view.resolveUnqualifiedName("json")),
        ).forEach { destinations ->
            assertEquals("core.base.option", destinations.primary.module.modulePathText)
            assertTrue(destinations.shadowed.isEmpty())
            assertEquals(listOf("core.base.json"), destinations.conflicts.map { it.module.modulePathText })
        }
    }

    fun testSameAliasWithDifferentRootDirsIsConflictNotShadow() {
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
            val destinations = requireNotNull(view.resolveUnqualifiedName("h"))

            assertEquals(listOf("from_b"), destinations.primary.module.apis.map { it.name })
            assertTrue(destinations.shadowed.isEmpty())
            assertEquals(listOf("from_a"), destinations.conflicts.single().module.apis.map { it.name })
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
            val destinations = requireNotNull(view.resolveUnqualifiedName("h"))

            assertEquals(listOf("from_a"), destinations.primary.module.apis.map { it.name })
            assertEquals(1, destinations.shadowed.size)
            assertTrue(destinations.conflicts.isEmpty())
            assertEquals(destinations.primary.module.resolutionKey, destinations.shadowed.single().module.resolutionKey)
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
            val first = requireNotNull(view.resolveReceiverName("first")).primary
            val second = requireNotNull(view.resolveReceiverName("second")).primary
            assertEquals("import(\"core.base.json\", {alias = \"first\"})", view.importCallOf(first)?.text)
            assertEquals("import(\"core.base.json\", {alias = \"second\"})", view.importCallOf(second)?.text)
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
            val json = requireNotNull(view.resolveReceiverName("json")).primary
            assertEquals("import(\"core.base.json\")", view.importCallOf(json)?.text)
            val inherited = requireNotNull(view.resolveReceiverName("_super")).primary
            assertEquals("inherit(\"core.base.json\")", view.importCallOf(inherited)?.text)
        }
    }
}
