package io.xmake.lang.xmake.analysis.modules

import com.intellij.ide.impl.OpenProjectTask
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileTypes.FileTypes
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ex.ProjectManagerEx
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.testFramework.LightVirtualFile
import com.intellij.testFramework.PlatformTestUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.dialect.LuaDialect
import io.xmake.lang.xmake.language.XMakeFileType
import io.xmake.lang.xmake.language.luaDialect
import io.xmake.project.language.XMakeApis
import java.io.InputStream

class LocalModulePsiExportCacheTest : XMakeTestCase() {

    fun testSharedFileKeepsIndependentTextExportsForEachProject() {
        val text = "function project_specific() end\nfunction always_visible() end"
        val file = CountingModuleFile(text)
        fun exports(owner: Project) =
            requireNotNull(LocalModulePsiExportCache.get(owner, file)).publicFunctionDeclarations.map { it.name }

        val other = newProject()
        try {
            val visible = listOf("project_specific", "always_visible")
            assertEquals(visible, exports(project))
            assertEquals(visible, exports(other))

            publishXMakeApis(XMakeApis(scriptBuiltinApis = listOf("project_specific")))
            val rounds = 8
            val before = file.reads
            repeat(rounds) {
                assertEquals(listOf("always_visible"), exports(project))
                assertEquals(visible, exports(other))
            }
            // Allow eviction, but switching projects should not reread the module on every round.
            val reads = file.reads - before
            assertTrue("$reads source reads in $rounds rounds", reads < rounds)

            publishXMakeApis(recordedApis())
            assertEquals(visible, exports(other))
            assertEquals(visible, exports(project))
        } finally {
            PlatformTestUtil.forceCloseProjectWithoutSaving(other)
        }
    }

    fun testTextExportsTrackUnsavedEditsAndKeepOnlyDetachedDeclarations() {
        val text = "function exported() end\nlocal M = {}\nfunction M.member() end\nreturn M"
        val file = configureEditableModule(text).virtualFile
        val first = requireNotNull(LocalModulePsiExportCache.get(project, file))
        val global = first.publicFunctionDeclarations.single()
        val member = first.tableMemberDeclarations.single()
        assertEquals(text.indexOf("exported"), global.declarationOffset)
        assertEquals(text.indexOf("member"), member.declarationOffset)
        assertNull(global.resolveDeclarationElement())
        assertNull(member.resolveDeclarationElement())

        replaceEditableModuleText(text.replace("member", "changed"))
        repeat(2) {
            val updated = requireNotNull(LocalModulePsiExportCache.get(project, file))
            assertEquals("exported", updated.publicFunctionDeclarations.single().name)
            assertEquals("changed", updated.tableMemberDeclarations.single().name)
        }
    }

    fun testReturnsStableExtractionForUnchangedPsi() {
        val file = configureEditableModule(
            """
            function exported()
            end
            """.trimIndent(),
        )

        repeat(2) {
            val exports = requireNotNull(LocalModulePsiExportCache.get(file))
            val declaration = exports.publicFunctionDeclarations.single()
            assertEquals("exported", declaration.name)
            assertEquals("exported", declaration.resolveDeclarationElement()?.text)
        }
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

    fun testPsiExportsFollowTheActiveDialect() {
        val file = configureXMakeLua("function exported() end\nlocal x <const> = 1\nreturn { member = x }").virtualFile
        val manager = PsiManager.getInstance(project)
        fun exports(): LuaExportDeclarations {
            val psi = requireNotNull(manager.findFile(file))
            return requireNotNull(LocalModulePsiExportCache.get(psi))
        }

        assertEquals("member", exports().tableMemberDeclarations.single().name)

        project.luaDialect.fix(LuaDialect.LUA_5_5)
        assertEquals("member", exports().tableMemberDeclarations.single().name)

        // LuaJIT rejects <const>. After reparse only the independent global remains available.
        project.luaDialect.fix(LuaDialect.LUAJIT)
        PlatformTestUtil.waitWithEventsDispatching(
            "LuaJIT reparse",
            { exports().tableMemberDeclarations.isEmpty() },
            10,
        )
        assertTrue(exports().tableMemberDeclarations.isEmpty())
        assertEquals("exported", exports().publicFunctionDeclarations.single().name)
    }

    // A file without a document exposes source reads without inspecting the cache.
    private class CountingModuleFile(text: String) : LightVirtualFile("shared.bin", FileTypes.UNKNOWN, text) {
        var reads = 0
            private set

        override fun getInputStream(): InputStream {
            reads++
            return super.getInputStream()
        }
    }

    private fun newProject(): Project {
        val path = temporaryDirectory("module-exports").toPath()
        val options = OpenProjectTask {
            isNewProject = true
            useDefaultProjectAsTemplate = true
        }
        return requireNotNull(ProjectManagerEx.getInstanceEx().newProject(path, options))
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
