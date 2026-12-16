package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.dialect.LuaDialect
import io.xmake.lang.xmake.language.XMakeFileType
import io.xmake.lang.xmake.language.luaDialect
import io.xmake.project.language.XMakeApis
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame

class LocalModulePsiExportCacheTest : XMakeTestCase() {

    fun testReturnsStableExtractionForUnchangedPsi() {
        val file = configureEditableModule(
            """
            function exported()
            end
            """.trimIndent(),
        )

        val first = requireNotNull(LocalModulePsiExportCache.get(file))
        val second = requireNotNull(LocalModulePsiExportCache.get(file))

        assertEquals(
            listOf("exported"),
            first.publicFunctionDeclarations.map { it.name },
        )
        assertSame(first, second)
    }

    fun testInvalidatesAfterPsiModification() {
        val file = configureEditableModule(
            """
            function first()
            end
            """.trimIndent(),
        )

        val before = requireNotNull(LocalModulePsiExportCache.get(file))
        assertEquals(listOf("first"), before.publicFunctionDeclarations.map { it.name })

        replaceEditableModuleText(
            """
            function first()
            end
            function added() end
            dynamic = make_api()
            """.trimIndent(),
        )

        val changed = requireNotNull(LocalModulePsiExportCache.get(myFixture.file))
        assertNotSame(before, changed)
        assertEquals(listOf("first", "added"), changed.publicFunctionDeclarations.map { it.name })
    }

    fun testInvalidatesAfterProjectApiReload() {
        val file = configureEditableModule(
            """
            function dynamic_builtin()
            end
            function public_api()
            end
            """.trimIndent(),
        )
        assertEquals(
            listOf("dynamic_builtin", "public_api"),
            requireNotNull(LocalModulePsiExportCache.get(file)).publicFunctionDeclarations.map { it.name },
        )

        publishXMakeApis(XMakeApis(
            scriptBuiltinApis = listOf("dynamic_builtin"),
        ))

        assertEquals(
            listOf("public_api"),
            requireNotNull(LocalModulePsiExportCache.get(myFixture.file)).publicFunctionDeclarations.map { it.name },
        )
    }

    /** The text parses by the Lua dialect in use, so the exports are read again once another
     *  one is in use, and stay while it does not change. */
    fun testIsReadAgainOnceAnotherDialectIsInUse() {
        val file = configureEditableModule(
            """
            function exported()
            end
            """.trimIndent(),
        )
        val first = requireNotNull(LocalModulePsiExportCache.get(file))

        project.luaDialect.fix(LuaDialect.LUA_5_5)
        assertSame(first, LocalModulePsiExportCache.get(file))

        project.luaDialect.fix(LuaDialect.LUAJIT)

        val readAgain = requireNotNull(LocalModulePsiExportCache.get(file))
        assertNotSame(first, readAgain)
        assertEquals(listOf("exported"), readAgain.publicFunctionDeclarations.map { it.name })
    }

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
