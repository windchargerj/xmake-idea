package io.xmake.lang.xmake.analysis.imports.lookup

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.language.XMakeFile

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
                    json.encode({})
                end)
            target_end()
            """.trimIndent()
        )

        val identifier = jsonIdentifier(file)

        val view = project.testImportLookup().viewAt(file, identifier)
        val binding = view.resolveReceiverBindingDestinations("json")?.primary

        assertEquals("core.base.json", binding?.module?.identifier)
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val declaration = view.getDeclarationElement(requireNotNull(binding))
            assertTrue(declaration != null && declaration.isValid)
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
        val destination = requireNotNull(view.resolveReceiverBindingDestinations("json")).primary

        val failure = ApplicationManager.getApplication().executeOnPooledThread<Throwable?> {
            runCatching { view.getDeclarationElement(destination) }.exceptionOrNull()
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
        val destination = requireNotNull(view.resolveReceiverBindingDestinations("json")).primary
        val oldDeclaration = ReadAction.computeBlocking<PsiElement, RuntimeException> {
            requireNotNull(view.getDeclarationElement(destination))
        }
        val oldRange = ReadAction.computeBlocking<TextRange, RuntimeException> { oldDeclaration.textRange }
        val document = requireNotNull(PsiDocumentManager.getInstance(project).getDocument(file))

        WriteCommandAction.runWriteCommandAction(project) {
            document.deleteString(oldRange.startOffset, oldRange.endOffset)
        }
        PsiDocumentManager.getInstance(project).commitDocument(document)

        assertFalse(ReadAction.computeBlocking<Boolean, RuntimeException> { oldDeclaration.isValid })
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val sameViewDeclaration = view.getDeclarationElement(destination)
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
        val refreshedDestination = requireNotNull(refreshedView.resolveReceiverBindingDestinations("json")).primary
        ReadAction.computeBlocking<Unit, RuntimeException> {
            val refreshedDeclaration = requireNotNull(refreshedView.getDeclarationElement(refreshedDestination))
            assertTrue(refreshedDeclaration.isValid)
            assertTrue(
                refreshedDeclaration.text.contains("core.base.option")
            )
        }
    }

    fun testImportLookupReturnsReceiverBindingConflictsFromImportLookup() {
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

        val destinations = project.testImportLookup().viewAt(file).resolveReceiverBindingDestinations("json")

        assertEquals("core.base.option", destinations?.primary?.module?.identifier)
        assertEquals(listOf("core.base.json"), destinations?.conflicts?.map { it.module.identifier })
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

        val destinations = requireNotNull(project.testImportLookup().viewAt(file).resolveUnqualifiedBindingDestinations("json"))

        assertEquals("core.base.json", destinations.primary.module.identifier)
        assertEquals(1, destinations.shadowed.size)
        assertEquals("core.base.json", destinations.shadowed.first().module.identifier)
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

        val destinations = requireNotNull(project.testImportLookup().viewAt(file).resolveUnqualifiedBindingDestinations("json"))

        assertEquals("core.base.option", destinations.primary.module.identifier)
        assertTrue(destinations.shadowed.isEmpty())
        assertEquals(listOf("core.base.json"), destinations.conflicts.map { it.module.identifier })
    }

    fun testSameAliasWithDifferentRootDirsIsConflictNotShadow() {
        addLuaModule("mods/a/hello.lua", "from_a")
        addLuaModule("mods/b/hello.lua", "from_b")
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("hello", {rootdir = "mods/a", alias = "h"})
                    import("hello", {rootdir = "mods/b", alias = "h"})
                end)
            target_end()
            """.trimIndent()
        )

        val destinations = requireNotNull(project.testImportLookup().viewAt(file).resolveUnqualifiedBindingDestinations("h"))

        assertEquals(listOf("from_b"), destinations.primary.module.apis.map { it.name })
        assertTrue(destinations.shadowed.isEmpty())
        assertEquals(listOf("from_a"), destinations.conflicts.single().module.apis.map { it.name })
    }

    fun testEquivalentRootDirSpellingsShareIdentity() {
        addLuaModule("mods/a/hello.lua", "from_a")
        val file = configureXMakeLua(
            """
            target("demo")
                on_load(function (target)
                    import("hello", {rootdir = "mods/a", alias = "h"})
                    import("hello", {rootdir = "./mods/a", alias = "h"})
                end)
            target_end()
            """.trimIndent()
        )

        val destinations = requireNotNull(project.testImportLookup().viewAt(file).resolveUnqualifiedBindingDestinations("h"))

        assertEquals(listOf("from_a"), destinations.primary.module.apis.map { it.name })
        assertEquals(1, destinations.shadowed.size)
        assertTrue(destinations.conflicts.isEmpty())
        assertEquals(destinations.primary.module.resolutionKey, destinations.shadowed.single().module.resolutionKey)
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
            val first = requireNotNull(view.resolveReceiverBindingDestinations("first")).primary
            val second = requireNotNull(view.resolveReceiverBindingDestinations("second")).primary
            assertEquals("import(\"core.base.json\", {alias = \"first\"})", view.getDeclarationElement(first)?.text)
            assertEquals("import(\"core.base.json\", {alias = \"second\"})", view.getDeclarationElement(second)?.text)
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
            val json = requireNotNull(view.resolveReceiverBindingDestinations("json")).primary
            assertEquals("import(\"core.base.json\")", view.getDeclarationElement(json)?.text)
            val inherited = requireNotNull(view.resolveReceiverBindingDestinations("_super")).primary
            assertEquals("inherit(\"core.base.json\")", view.getDeclarationElement(inherited)?.text)
        }
    }

    private fun jsonIdentifier(file: XMakeFile): LuaIdentifier =
        PsiTreeUtil.findChildrenOfType(file, LuaIdentifier::class.java)
            .filter { it.text == "json" }
            .minBy { it.textOffset }

    private fun addLuaModule(path: String, vararg functions: String) =
        myFixture.addFileToProject(
            path,
            functions.joinToString(separator = "\n\n") { name ->
                """
                function $name()
                end
                """.trimIndent()
            }
        )
}
