package io.xmake.lang.xmake.analysis.modules

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.SmartPsiElementPointer
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaIdentifier

class PsiModuleExport private constructor(
    val name: String,
    private val declarationPointer: SmartPsiElementPointer<PsiElement>?,
    private val declarationFilePointer: SmartPsiElementPointer<PsiFile>?,
    private val sourceProject: Project?,
    private val sourceVirtualFile: VirtualFile?,
    val declarationOffset: Int?,
    val declarationText: String?
) {
    @RequiresReadLock
    fun resolveDeclarationElement(): PsiElement? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        ProgressManager.checkCanceled()
        if (sourceProject?.isDisposed == true) {
            return null
        }
        return resolveFromDeclarationPointer()
            ?: resolveFromFile()
            ?: resolveFromSourceVirtualFile()
    }

    @RequiresReadLock
    fun attachSourceFile(project: Project, file: VirtualFile): PsiModuleExport {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        ProgressManager.checkCanceled()
        if (
            project.isDisposed ||
            !file.isValid ||
            sourceProject?.let { it !== project } == true ||
            declarationPointer?.project?.let { it !== project } == true ||
            declarationFilePointer?.project?.let { it !== project } == true
        ) {
            return this
        }
        val psiFile = PsiManager.getInstance(project).findFile(file)
            ?.takeIf { it.isValid && it.project === project && it.virtualFile == file }
        val filePointer = psiFile?.let {
            SmartPointerManager.getInstance(project).createSmartPsiElementPointer(it)
        }
        val sourceChanged = sourceVirtualFile != file
        return PsiModuleExport(
            name = name,
            declarationPointer = declarationPointer.takeUnless { sourceChanged },
            declarationFilePointer = filePointer ?: declarationFilePointer.takeUnless { sourceChanged },
            sourceProject = project,
            sourceVirtualFile = file,
            declarationOffset = declarationOffset,
            declarationText = declarationText
        )
    }

    companion object {
        @RequiresReadLock
        fun fromPsi(
            name: String,
            declarationElement: PsiElement
        ): PsiModuleExport {
            ApplicationManager.getApplication().assertReadAccessAllowed()
            ProgressManager.checkCanceled()
            if (!declarationElement.isValid) {
                return detached(name = name, declarationText = null)
            }
            val project = declarationElement.project
            if (project.isDisposed) {
                return detached(name = name, declarationText = null)
            }
            val containingFile = declarationElement.containingFile
            if (
                containingFile == null ||
                !containingFile.isValid ||
                containingFile.project !== project ||
                containingFile.virtualFile?.isValid == false
            ) {
                return detached(name = name, declarationText = null)
            }
            val pointerManager = SmartPointerManager.getInstance(project)
            return PsiModuleExport(
                name = name,
                declarationPointer = pointerManager.createSmartPsiElementPointer(declarationElement),
                declarationFilePointer = pointerManager.createSmartPsiElementPointer(containingFile),
                sourceProject = project,
                sourceVirtualFile = containingFile.virtualFile,
                declarationOffset = declarationElement.textOffset,
                declarationText = declarationElement.text
            )
        }

        fun detached(
            name: String,
            declarationOffset: Int? = null,
            declarationText: String? = name
        ): PsiModuleExport =
            PsiModuleExport(
                name = name,
                declarationPointer = null,
                declarationFilePointer = null,
                sourceProject = null,
                sourceVirtualFile = null,
                declarationOffset = declarationOffset,
                declarationText = declarationText
            )
    }

    private fun resolveFromDeclarationPointer(): PsiElement? {
        val pointer = declarationPointer ?: return null
        if (pointer.project.isDisposed || sourceProject?.let { pointer.project !== it } == true) {
            return null
        }
        val declaration = pointer.element ?: return null
        return declaration.takeIf(::isCorrelatedDeclaration)
    }

    private fun resolveFromFile(): PsiElement? {
        val pointer = declarationFilePointer ?: return null
        if (pointer.project.isDisposed || sourceProject?.let { pointer.project !== it } == true) {
            return null
        }
        val file = pointer.element ?: return null
        return resolveFromPsiFile(file)
    }

    private fun resolveFromPsiFile(file: PsiFile): PsiElement? {
        ProgressManager.checkCanceled()
        if (!isCorrelatedFile(file)) {
            return null
        }
        val offset = declarationOffset ?: return null
        if (offset !in 0 until file.textLength) {
            return null
        }
        val leaf = file.findElementAt(offset) ?: return null
        val identifier = (leaf as? LuaIdentifier)
            ?: PsiTreeUtil.getParentOfType(leaf, LuaIdentifier::class.java, false)
        return identifier
            ?.takeIf { it.textRange.containsOffset(offset) && isCorrelatedDeclaration(it) }
            ?: findIdentifierAtRecordedOffset(file)
            ?: leaf.takeIf {
                it.isValid &&
                    it.project === file.project &&
                    it.containingFile === file &&
                    it.textRange.containsOffset(offset) &&
                    file.textMatchesRecordedDeclaration(offset)
            }
    }

    private fun resolveFromSourceVirtualFile(): PsiElement? {
        val project = sourceProject ?: return null
        if (project.isDisposed) {
            return null
        }
        val sourceFile = sourceVirtualFile?.takeIf { it.isValid } ?: return null
        ProgressManager.checkCanceled()
        val psiFile = PsiManager.getInstance(project).findFile(sourceFile) ?: return null
        return resolveFromPsiFile(psiFile)
    }

    private fun isCorrelatedDeclaration(element: PsiElement): Boolean {
        ProgressManager.checkCanceled()
        if (!element.isValid) {
            return false
        }
        val project = sourceProject ?: element.project
        if (project.isDisposed || element.project !== project) {
            return false
        }
        val file = element.containingFile ?: return false
        return isCorrelatedFile(file) && matchesDeclarationText(element)
    }

    private fun isCorrelatedFile(file: PsiFile): Boolean {
        if (!file.isValid) {
            return false
        }
        val project = sourceProject ?: file.project
        if (project.isDisposed || file.project !== project) {
            return false
        }
        val virtualFile = file.virtualFile
        if (virtualFile?.isValid == false) {
            return false
        }
        val expectedVirtualFile = sourceVirtualFile
        if (expectedVirtualFile != null && (!expectedVirtualFile.isValid || virtualFile != expectedVirtualFile)) {
            return false
        }
        val recordedFile = declarationFilePointer
            ?.takeUnless { it.project.isDisposed }
            ?.element
        return recordedFile == null ||
            recordedFile === file ||
            (
                    recordedFile.isValid &&
                    recordedFile.project === project &&
                    virtualFile != null &&
                    recordedFile.virtualFile == virtualFile
            )
    }

    private fun matchesDeclarationText(element: PsiElement): Boolean =
        declarationText == null || element.text == declarationText

    private fun findIdentifierAtRecordedOffset(file: PsiFile): PsiElement? {
        val offset = declarationOffset ?: return null
        var result: LuaIdentifier? = null
        ProgressManager.checkCanceled()
        PsiTreeUtil.processElements(file) { element ->
            ProgressManager.checkCanceled()
            val identifier = element as? LuaIdentifier
            if (
                identifier != null &&
                identifier.textRange.containsOffset(offset) &&
                isCorrelatedDeclaration(identifier)
            ) {
                result = identifier
                false
            } else {
                true
            }
        }
        return result
    }

    private fun PsiFile.textMatchesRecordedDeclaration(offset: Int): Boolean {
        val text = declarationText ?: return true
        ProgressManager.checkCanceled()
        return offset + text.length <= textLength &&
            getText().regionMatches(offset, text, 0, text.length)
    }
}
