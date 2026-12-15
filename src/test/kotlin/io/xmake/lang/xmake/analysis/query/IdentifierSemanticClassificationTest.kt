package io.xmake.lang.xmake.analysis.query

import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.PsiManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.AppExecutorUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.analysis.classification.identifier.LuaHostIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.StructuralIdentifierClassification
import io.xmake.lang.xmake.analysis.classification.identifier.XMakeOverlayIdentifierClassification
import io.xmake.lang.xmake.analysis.diagnostics.XMakeDiagnosticKind
import io.xmake.lang.xmake.ide.highlighting.XMakeTextAttributes
import io.xmake.lang.xmake.language.XMakeFileType
import java.util.concurrent.TimeUnit

class IdentifierSemanticClassificationTest : XMakeTestCase() {

    private fun diagnosticsOf(identifier: LuaIdentifier) =
        IdentifierSemanticQuery.view(identifier)?.diagnostics.orEmpty()

    private fun classificationOf(identifier: LuaIdentifier) =
        IdentifierSemanticQuery.view(identifier)?.classification

    fun testValidationErrorSuppressesHighlightSemantics() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    set_<caret>project("demo")
                end)
            target_end()
            """.trimIndent()
        )

        assertTrue(diagnosticsOf(identifier).any { it.kind == XMakeDiagnosticKind.VALIDATION_ERROR })
        assertNull(classificationOf(identifier))
    }

    fun testUnresolvedIdentifierSuppressesHighlightSemantics() {
        val identifier = identifierAtCaret(
            """
            missing_<caret>api()
            """.trimIndent()
        )

        assertNull(classificationOf(identifier))
    }

    fun testLocalVariableKeepsItsClassification() {
        val identifier = identifierAtCaret(
            """
            local value = 1
            local copy = va<caret>lue
            """.trimIndent()
        )

        assertEquals(
            LuaHostIdentifierClassification.LOCAL_VARIABLE,
            classificationOf(identifier),
        )
    }

    fun testConfigurationDomainEntryKeepsItsClassification() {
        val identifier = identifierAtCaret(
            """
            tar<caret>get("demo")
                set_kind("binary")
            target_end()
            """.trimIndent()
        )

        assertEquals(
            StructuralIdentifierClassification.CONFIGURATION_DOMAIN_ENTRY,
            classificationOf(identifier),
        )
    }

    fun testModuleCallKeepsItsClassification() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    import("core.base.json", {alias = "j"})
                    j.enco<caret>de({})
                end)
            target_end()
            """.trimIndent()
        )

        assertEquals(XMakeOverlayIdentifierClassification.MODULE_CALL, classificationOf(identifier))
    }

    fun testInstanceMethodKeepsItsClassification() {
        val identifier = identifierAtCaret(
            """
            target("demo")
                on_load(function (target)
                    target:na<caret>me()
                end)
            target_end()
            """.trimIndent()
        )

        assertEquals(XMakeOverlayIdentifierClassification.INSTANCE_METHOD, classificationOf(identifier))
    }

    fun testHighlightQueryRequiresCallerReadAccess() {
        val identifier = identifierAtCaret("local val<caret>ue = 1")
        val failure = AppExecutorUtil.getAppExecutorService().submit<Any> {
            runCatching { classificationOf(identifier) }.exceptionOrNull()
                ?: "no failure"
        }.get(30, TimeUnit.SECONDS)

        assertTrue(failure.toString(), failure is AssertionError)
    }

    fun testInvalidatedIdentifierHasNoClassification() {
        val identifier = identifierAtCaret("local val<caret>ue = 1")
        configureXMakeLua("local replacement = 2")

        assertFalse(identifier.isValid)
        assertNull(classificationOf(identifier))
    }

    private fun openNestedXMakeLua(relativePath: String, code: String) {
        val file = myFixture.addFileToProject(relativePath, code)
        myFixture.openFileInEditor(file.virtualFile)
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
    }

    fun testNestedXMakeLuaFileKeepsFileType() {
        openNestedXMakeLua("subdir/xmake.lua", "target(\"demo\")\ntarget_end()\n")
        val virtualFile = myFixture.file.virtualFile ?: error("no virtual file (light fixture)")
        assertEquals(XMakeFileType, virtualFile.fileType)
    }

    fun testNestedXMakeLuaFileKeepsHighlightSemantics() {
        openNestedXMakeLua("subdir/xmake.lua", "tar<caret>get(\"demo\")\n    set_kind(\"binary\")\ntarget_end()\n")
        val classification = classificationOf(identifierAtCaret())
        assertNotNull("nested xmake.lua must keep overlay highlight semantics", classification)
    }

    fun testNestedFileWithRootProjectFilePresentKeepsHighlightSemantics() {
        myFixture.addFileToProject(
            "xmake.lua",
            "target(\"cmsis\")\n    set_kind(\"binary\")\n    add_files(\"src/**.c\")\ntarget_end()\n",
        )
        openNestedXMakeLua(
            "src/xmake.lua",
            "tar<caret>get(\"demo\")\n    set_kind(\"binary\")\ntarget_end()\n",
        )
        val classification = classificationOf(identifierAtCaret())
        assertNotNull(
            "nested xmake.lua must keep overlay semantics even when a root xmake.lua exists",
            classification,
        )
    }

    fun testNestedXMakeLuaDaemonHighlightingUsesConfigurationPalette() {
        val raw = "tar<caret>get(\"demo\")\n    set_kind(\"binary\")\ntarget_end()\n"
        val caretOffset = raw.indexOf("<caret>")
        val text = raw.replace("<caret>", "")
        val file = myFixture.addFileToProject("subdir/xmake.lua", text)
        myFixture.openFileInEditor(file.virtualFile)
        myFixture.editor.caretModel.moveToOffset(caretOffset)
        val infos = myFixture.doHighlighting()
        val atCaret = infos.filter { it.startOffset <= caretOffset && it.endOffset > caretOffset }
        assertTrue(
            "nested file expected CONFIGURATION_DOMAIN_API at caret; actual keys: " +
                atCaret.mapNotNull { it.forcedTextAttributesKey?.externalName },
            atCaret.any { it.forcedTextAttributesKey == XMakeTextAttributes.XMAKE_LUA_CONFIGURATION_DOMAIN_API },
        )
    }

    fun testOutOfProjectXMakeLuaKeepsOverlaySemantics() {
        val outsideDir = temporaryDirectory("xmake-outside")
        val outsideFile = outsideDir.resolve("xmake.lua")
        outsideFile.writeText("target(\"demo\")\n    set_kind(\"binary\")\ntarget_end()\n")
        val vFile = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(outsideFile)
            ?: error("cannot refresh outside file")
        val psi = PsiManager.getInstance(project).findFile(vFile) ?: error("no psi for outside file")
        assertEquals(XMakeFileType, vFile.fileType)
        val identifier = PsiTreeUtil.findChildrenOfType(psi, LuaIdentifier::class.java)
            .first { it.text == "target" }
        val classification = classificationOf(identifier)
        assertNotNull(
            "xmake.lua outside the project content roots must keep overlay highlight semantics",
            classification,
        )
    }
}
