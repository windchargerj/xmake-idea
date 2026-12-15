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

    fun testFromPsiKeepsDeclarationIdentityAndMetadata() {
        val declaration = identifierAtCaret(
            """
            function expo<caret>rted()
            end
            """.trimIndent(),
        )

        val export = PsiModuleExport.fromPsi("exported", declaration)

        assertEquals("exported", export.name)
        assertEquals(declaration.textOffset, export.declarationOffset)
        assertEquals("exported", export.declarationText)
        assertSame(declaration, export.resolveDeclarationElement())
    }

    fun testDetachedKeepsMetadataWithoutPsiSource() {
        val export = PsiModuleExport.detached(
            name = "exported",
            declarationOffset = 17,
            declarationText = "exported",
        )

        assertEquals("exported", export.name)
        assertEquals(17, export.declarationOffset)
        assertEquals("exported", export.declarationText)
        assertNull(export.resolveDeclarationElement())
    }

    fun testSmartPointerTracksOffsetMovementWhileKeepingRecordedText() {
        val declaration = identifierAtCaret(
            """
            function expo<caret>rted()
            end
            """.trimIndent(),
        )
        val export = PsiModuleExport.fromPsi("exported", declaration)
        val recordedOffset = declaration.textOffset

        WriteCommandAction.runWriteCommandAction(project) {
            myFixture.editor.document.insertString(0, "-- prefix\n")
            PsiDocumentManager.getInstance(project).commitDocument(myFixture.editor.document)
        }

        val resolved = requireNotNull(export.resolveDeclarationElement())
        assertEquals("exported", resolved.text)
        assertTrue(resolved.textOffset > recordedOffset)
    }

    fun testDetachedExportResolvesThroughExactFileOffsetAndTextFallback() {
        val declaration = identifierAtCaret(
            """
            function public_<caret>api()
            end
            """.trimIndent(),
        )
        val export = PsiModuleExport.detached(
            name = "public_api",
            declarationOffset = declaration.textOffset,
            declarationText = declaration.text,
        ).attachSourceFile(project, requireNotNull(declaration.containingFile.virtualFile))

        assertEquals("public_api", export.resolveDeclarationElement()?.text)
    }

    fun testFallbackRejectsOffsetAndTextMismatch() {
        val declaration = identifierAtCaret(
            """
            function public_<caret>api()
            end
            """.trimIndent(),
        )
        val sourceFile = requireNotNull(declaration.containingFile.virtualFile)
        val wrongText = PsiModuleExport.detached(
            name = "public_api",
            declarationOffset = declaration.textOffset,
            declarationText = "different",
        ).attachSourceFile(project, sourceFile)
        val wrongOffset = PsiModuleExport.detached(
            name = "public_api",
            declarationOffset = declaration.textOffset + declaration.textLength + 1,
            declarationText = declaration.text,
        ).attachSourceFile(project, sourceFile)

        assertNull(wrongText.resolveDeclarationElement())
        assertNull(wrongOffset.resolveDeclarationElement())
    }

    fun testPlainTextPsiFallbackUsesRecordedOffsetAndText() {
        val sourceFile = LightVirtualFile(
            "module.lua",
            PlainTextLanguage.INSTANCE,
            "function greet()\nend",
        )
        val export = PsiModuleExport.detached(
            name = "greet",
            declarationOffset = 9,
            declarationText = "greet",
        ).attachSourceFile(project, sourceFile)

        val resolved = requireNotNull(export.resolveDeclarationElement())
        assertTrue(resolved.text.contains("greet"))
        assertEquals(sourceFile, resolved.containingFile?.virtualFile)
    }

    fun testAttachSourceFileRebindsTemporaryPsiToAuthoritativeVirtualFile() {
        val temporaryFile = PsiFileFactory.getInstance(project).createFileFromText(
            "temporary.lua",
            XMakeFileType,
            "function greet()\nend",
        )
        val temporaryDeclaration = requireNotNull(
            PsiTreeUtil.findChildOfType(temporaryFile, LuaIdentifier::class.java),
        )
        val sourceFile = LightVirtualFile(
            "module.lua",
            PlainTextLanguage.INSTANCE,
            "function greet()\nend",
        )

        val rebound = PsiModuleExport.fromPsi("greet", temporaryDeclaration)
            .attachSourceFile(project, sourceFile)
        val resolved = requireNotNull(rebound.resolveDeclarationElement())

        assertNotSame(temporaryFile, resolved.containingFile)
        assertEquals(sourceFile, resolved.containingFile?.virtualFile)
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

    fun testDisposedProjectReturnsNullBeforePointerDereference() {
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

    fun testCancellationPropagatesBeforePointerOrPsiTraversal() {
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
