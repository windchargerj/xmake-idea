package io.xmake.lang.xmake.analysis.modules

import com.intellij.ide.impl.OpenProjectTask
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileTypes.PlainTextLanguage
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.ex.ProjectManagerEx
import com.intellij.openapi.util.Computable
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightVirtualFile
import com.intellij.util.concurrency.AppExecutorUtil
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.lua.psi.LuaIdentifier
import io.xmake.lang.xmake.language.XMakeFileType
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class PsiModuleExportTest : XMakeTestCase() {

    fun testFunctionNavigationFollowsEditsBeforeTheDeclaration() = code {
        "function greet() end"
    }.editor {
        val export = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file).single()
        assertSame(identifiers("greet").single(), export.resolveDeclarationElement())

        // The old offset now contains the same spelling in a comment.
        WriteCommandAction.runWriteCommandAction(project) {
            editor.document.insertString(0, "-- visit greet()\n")
            PsiDocumentManager.getInstance(project).commitDocument(editor.document)
        }

        assertSame(identifiers("greet").single(), export.resolveDeclarationElement())
    }

    fun testAnOldExportDoesNotNavigateToALongerNameOrACallAtTheSameOffset() {
        val original = "function greet() end"
        val detached = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(project, original).single()
        for (replacement in listOf("function greeting() end", "result = greet()")) {
            val file = configureXMakeLua(original)
            val live = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(file).single()
            val attached = detached.attachSourceFile(project, requireNotNull(file.virtualFile))
            val document = myFixture.editor.document
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(replacement)
                PsiDocumentManager.getInstance(project).commitDocument(document)
            }

            assertNull("Original declaration after edit to $replacement", live.resolveDeclarationElement())
            assertNull("Text export after edit to $replacement", attached.resolveDeclarationElement())
        }
    }

    fun testReturnedMembersNavigateToTheirKeysInsteadOfTheFunctionTheyExpose() {
        val source = """
            local function greet() end
            return { greet = greet, ["hello"] = greet }
        """.trimIndent()
        val file = configureXMakeLua(source)
        val sourceFile = requireNotNull(file.virtualFile)
        val identifier = requireNotNull(file.findElementAt(source.indexOf("greet =")))
        val live = LocalModuleExportExtractor.extractReturnedTableFacts(file)
        val attached = LocalModuleExportExtractor.extractReturnedTableFacts(project, source)
            .map { it.attachSourceFile(project, sourceFile) }

        for (members in listOf(live, attached)) {
            val greet = members.single { it.name == "greet" }
            assertSame(identifier, greet.resolveDeclarationElement())

            val hello = members.single { it.name == "hello" }
            val key = requireNotNull(hello.resolveDeclarationElement())
            assertSame(file, key.containingFile)
            assertEquals(source.indexOf("\"hello\""), key.textOffset)
            assertEquals("\"hello\"", key.text)
        }
    }

    fun testAStringValueAtTheFormerKeyPositionIsNotADeclaration() {
        val source = """return {["hello"] = true}"""
        val member = LocalModuleExportExtractor.extractReturnedTableFacts(project, source).single()
        val file = configureXMakeLua("""return { "hello" }""")
        val attached = member.attachSourceFile(project, requireNotNull(file.virtualFile))

        assertNull(attached.resolveDeclarationElement())
    }

    fun testPlainTextNavigationRequiresTheWholeNameAtItsRecordedPosition() {
        // The extra space lets a longer identifier start one character before the old name.
        val source = "function  greet() end"
        val export = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(project, source).single()
        val file = LightVirtualFile("module.txt", PlainTextLanguage.INSTANCE, source)
        val target = requireNotNull(export.attachSourceFile(project, file).resolveDeclarationElement())
        assertEquals(file, target.containingFile.virtualFile)
        assertTrue(target.textRange.contains(source.indexOf("greet")))

        val changes = listOf(
            "function  greet_more() end",
            "function agreet() end",
            "function  other() end -- greet",
        )
        for (changed in changes) {
            val edited = LightVirtualFile("module.txt", PlainTextLanguage.INSTANCE, changed)
            assertNull(changed, export.attachSourceFile(project, edited).resolveDeclarationElement())
        }
    }

    fun testAttachingTheSourceFileReplacesTheTemporaryNavigationTarget() {
        val source = "function greet() end"
        val temporary = PsiFileFactory.getInstance(project).createFileFromText("temporary.lua", XMakeFileType, source)
        val export = LocalModuleExportExtractor.extractTopLevelPublicFunctionFacts(temporary).single()
        val file = LightVirtualFile("module.txt", PlainTextLanguage.INSTANCE, source)

        val rebound = export.attachSourceFile(project, file)
        assertEquals(file, rebound.resolveDeclarationElement()?.containingFile?.virtualFile)
    }

    fun testInvalidatedFileDoesNotResolve() {
        val declaration = identifierAtCaret("function expo<caret>rted() end")
        val export = PsiModuleExport.fromPsi("exported", declaration)
        val file = requireNotNull(declaration.containingFile)

        ApplicationManager.getApplication().runWriteAction { file.delete() }

        assertNull(export.resolveDeclarationElement())
    }

    fun testInvalidPsiCreationPreservesUnknownSourceMetadata() {
        val declaration = identifierAtCaret("function expo<caret>rted() end")
        val file = requireNotNull(declaration.containingFile)
        ApplicationManager.getApplication().runWriteAction { file.delete() }

        val export = PsiModuleExport.fromPsi("exported", declaration)

        assertNull(export.declarationOffset)
        assertNull(export.declarationText)
        assertNull(export.resolveDeclarationElement())
    }

    fun testClosingTheProjectInvalidatesItsNavigationTarget() {
        val projectPath = Files.createTempDirectory("psi-module-export-test")
        val secondProject = requireNotNull(
            ProjectManagerEx.getInstanceEx().newProject(
                projectPath,
                OpenProjectTask {
                    isNewProject = true
                    useDefaultProjectAsTemplate = true
                },
            ),
        )
        val export = try {
            ReadAction.computeBlocking<PsiModuleExport, RuntimeException> {
                val file = PsiFileFactory.getInstance(secondProject).createFileFromText(
                    "module.lua",
                    XMakeFileType,
                    "function exported() end",
                )
                val declaration = requireNotNull(
                    PsiTreeUtil.findChildOfType(file, LuaIdentifier::class.java),
                )
                PsiModuleExport.fromPsi("exported", declaration)
            }
        } finally {
            ProjectManagerEx.getInstanceEx().forceCloseProject(secondProject)
            projectPath.toFile().deleteRecursively()
        }

        assertNull(ReadAction.computeBlocking<PsiElement?, RuntimeException> { export.resolveDeclarationElement() })
    }

    fun testCreationAttachmentAndResolutionRequireCallerReadAccess() {
        val declaration = identifierAtCaret("function expo<caret>rted() end")
        val export = PsiModuleExport.fromPsi("exported", declaration)
        val sourceFile = requireNotNull(declaration.containingFile.virtualFile)

        assertPooledReadAccessFailure { PsiModuleExport.fromPsi("exported", declaration) }
        assertPooledReadAccessFailure { export.attachSourceFile(project, sourceFile) }
        assertPooledReadAccessFailure { export.resolveDeclarationElement() }
    }

    fun testNavigationPropagatesCancellation() {
        val declaration = identifierAtCaret("function expo<caret>rted() end")
        val export = PsiModuleExport.fromPsi("exported", declaration)
        val indicator = EmptyProgressIndicator().apply { cancel() }
        var canceled = false
        try {
            ProgressManager.getInstance().runProcess(
                Computable {
                    indicator.cancel()
                    export.resolveDeclarationElement()
                },
                indicator,
            )
        } catch (_: ProcessCanceledException) {
            canceled = true
        }

        assertTrue("resolution must propagate cancellation", canceled)
    }

    private fun assertPooledReadAccessFailure(action: () -> Unit) {
        val failure = AppExecutorUtil.getAppExecutorService().submit<Any> {
            runCatching(action).exceptionOrNull() ?: "no failure"
        }.get(30, TimeUnit.SECONDS)

        assertNotNull(failure)
        assertTrue(failure.toString(), failure is AssertionError)
    }
}
