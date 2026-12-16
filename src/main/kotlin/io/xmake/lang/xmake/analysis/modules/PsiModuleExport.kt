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
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.xmake.lang.lua.psi.LuaFile
import io.xmake.lang.lua.text.LuaLexicalPrimitives
import io.xmake.lang.xmake.analysis.lookup.ModuleMemberDeclaration

/** The exported name can differ from the source text, for example in `return { ["run"] = start }`. */
class PsiModuleExport private constructor(
    override val name: String,
    val declarationOffset: Int?,
    val declarationText: String?,
    private val source: Source?,
) : ModuleMemberDeclaration {

    private sealed class Source(val project: Project, val virtualFile: VirtualFile?) {
        class Parsed(file: PsiFile, element: PsiElement) : Source(file.project, file.virtualFile) {
            val declarationPointer: SmartPsiElementPointer<PsiElement>
            val filePointer: SmartPsiElementPointer<PsiFile>

            init {
                val pointers = SmartPointerManager.getInstance(project)
                declarationPointer = pointers.createSmartPsiElementPointer(element, file)
                filePointer = pointers.createSmartPsiElementPointer(file)
            }
        }

        // The Lua PSI used to scan this file was temporary. Only the physical file owns navigation.
        class Attached(project: Project, file: VirtualFile) : Source(project, file)

        fun owns(file: PsiFile): Boolean =
            file.isValid && file.project === project && file.virtualFile == virtualFile
    }

    @RequiresReadLock
    override fun resolveDeclarationElement(): PsiElement? {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        ProgressManager.checkCanceled()
        val origin = source ?: return null
        if (origin.project.isDisposed || origin.virtualFile?.isValid == false) return null

        val parsed = origin as? Source.Parsed
        val declaration = parsed?.declarationPointer?.element
        val recordedFile = parsed?.filePointer?.element
        if (recordedFile != null && !origin.owns(recordedFile)) return null

        // A pointer follows edits before the declaration. A rename invalidates this export.
        if (declaration != null && declaration.isValid) {
            ProgressManager.checkCanceled()
            if (declaration.project !== origin.project || declaration.text != declarationText) return null
            val owner = declaration.containingFile ?: return null
            if (!origin.owns(owner)) return null
            // A nonphysical file has no virtual identity across PSI instances.
            if (origin.virtualFile == null && recordedFile != null && owner !== recordedFile) return null
            return declaration.takeIf { currentExport(owner, it.textOffset) != null }
        }

        if (recordedFile != null) recoverAtOffset(recordedFile)?.let { return it }
        val physical = origin.virtualFile ?: return null
        ProgressManager.checkCanceled()
        val file = PsiManager.getInstance(origin.project).findFile(physical) ?: return null
        if (file === recordedFile || !origin.owns(file)) return null
        return recoverAtOffset(file)
    }

    private fun recoverAtOffset(file: PsiFile): PsiElement? {
        ProgressManager.checkCanceled()
        val offset = declarationOffset ?: return null
        if (offset !in 0 until file.textLength) return null
        if (file is LuaFile) {
            // Use the actual key or assignment chosen by the scanner, including quoted table keys.
            val current = currentExport(file, offset) ?: return null
            val parsed = current.source as? Source.Parsed ?: return null
            return parsed.declarationPointer.element?.takeIf {
                it.isValid && it.project === file.project && it.containingFile === file &&
                    it.textOffset == offset && it.text == current.declarationText
            }
        }

        // A plain text leaf can span the whole file. Its PSI can lag behind an unsaved document.
        if (!file.viewProvider.contents.matchesDeclaration(offset, declarationText ?: name)) return null
        if (currentExport(file, offset) == null) return null
        return file.findElementAt(offset)?.takeIf {
            it.isValid && it.project === file.project && it.containingFile === file && it.textRange.containsOffset(offset)
        }
    }

    // A pointer can survive a change of role: the same name can now be a call or a table value.
    // Reuse the cached exports for this revision instead of recognizing declaration syntax again.
    private fun currentExport(file: PsiFile, offset: Int): PsiModuleExport? {
        ProgressManager.checkCanceled()
        val exports = if (file is LuaFile) {
            LocalModulePsiExportCache.get(file)
        } else {
            LocalModulePsiExportCache.get(file.project, file.virtualFile ?: return null)
        } ?: return null

        val expected = declarationText ?: name
        fun matches(export: PsiModuleExport): Boolean =
            export.declarationOffset == offset && export.name == name && export.declarationText == expected

        return exports.publicFunctionDeclarations.firstOrNull(::matches)
            ?: exports.tableMemberDeclarations.firstOrNull(::matches)
    }

    private fun CharSequence.matchesDeclaration(offset: Int, expected: String): Boolean {
        ProgressManager.checkCanceled()
        if (expected.isEmpty() || !regionMatches(offset, expected, 0, expected.length)) return false

        fun insideIdentifier(index: Int): Boolean =
            index in 1 until length && LuaLexicalPrimitives.isIdentifierPart(this[index - 1]) &&
                LuaLexicalPrimitives.isIdentifierPart(this[index])

        return !insideIdentifier(offset) && !insideIdentifier(offset + expected.length)
    }

    @RequiresReadLock
    fun attachSourceFile(project: Project, file: VirtualFile): PsiModuleExport {
        ApplicationManager.getApplication().assertReadAccessAllowed()
        ProgressManager.checkCanceled()
        if (project.isDisposed || !file.isValid) return this
        if (source != null && (source.project !== project || source.virtualFile == file)) return this
        return PsiModuleExport(name, declarationOffset, declarationText, Source.Attached(project, file))
    }

    companion object {
        @RequiresReadLock
        fun fromPsi(name: String, declarationElement: PsiElement): PsiModuleExport {
            ApplicationManager.getApplication().assertReadAccessAllowed()
            ProgressManager.checkCanceled()
            if (!declarationElement.isValid || declarationElement.project.isDisposed) {
                return detached(name, declarationText = null)
            }
            val file = declarationElement.containingFile
            if (file == null || !file.isValid || file.project !== declarationElement.project ||
                file.virtualFile?.isValid == false
            ) {
                return detached(name, declarationText = null)
            }
            return PsiModuleExport(
                name, declarationElement.textOffset, declarationElement.text,
                Source.Parsed(file, declarationElement),
            )
        }

        fun detached(
            name: String,
            declarationOffset: Int? = null,
            declarationText: String? = name,
        ): PsiModuleExport = PsiModuleExport(name, declarationOffset, declarationText, source = null)
    }
}
