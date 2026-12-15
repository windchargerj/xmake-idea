package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.editor.Editor
import com.intellij.pom.PomTargetPsiElement
import com.intellij.psi.ManipulatableTarget
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReference
import com.intellij.psi.search.SearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.refactoring.listeners.RefactoringElementListener
import com.intellij.refactoring.rename.RenamePsiElementProcessor
import com.intellij.usageView.UsageInfo
import com.intellij.util.IncorrectOperationException
import com.intellij.util.containers.MultiMap
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStringManipulator
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclaredNames

/** Renames what a project declares: `target("core")` and every `add_deps("core")` that refers
 *  to it, across the description files the IDE reads as xmake. A name is the content of a
 *  string, which the platform's own renaming of named elements does not reach. */
class XMakeDeclaredNameRenameProcessor : RenamePsiElementProcessor() {

    private val strings = LuaStringManipulator()

    override fun canProcessElement(element: PsiElement): Boolean = declarationBehind(element) != null

    override fun findReferences(
        element: PsiElement,
        scope: SearchScope,
        searchInNonJavaFiles: Boolean,
    ): Collection<PsiReference> = namesReferringTo(declarationBehind(element) ?: return emptyList())

    override fun findExistingNameConflicts(
        element: PsiElement,
        newName: String,
        conflicts: MultiMap<PsiElement, String>,
        allRenames: Map<PsiElement, String>,
    ) {
        val name = declarationBehind(element) ?: return
        val keyword = XMakeDeclaredNames.keywordOf(name) ?: return
        if (XMakeDeclaredNames.declared(name, keyword).contains(newName)) {
            conflicts.putValue(element, "The project already declares $keyword '$newName'")
        }
    }

    override fun renameElement(
        element: PsiElement,
        newName: String,
        usages: Array<out UsageInfo>,
        listener: RefactoringElementListener?,
    ) {
        val name = declarationBehind(element) ?: return
        val referring = usages.mapNotNull { usage ->
            usage.getReference()?.takeIf { it.isReferenceTo(name) }
                ?.let { PsiTreeUtil.getParentOfType(it.element, LuaString::class.java, false) }
        }
        if (!strings.holdsAsIs(referring + name, newName)) {
            throw IncorrectOperationException("'$newName' cannot be written into every string holding '${nameIn(name)}' as it is")
        }
        strings.handleContentChange(name, newName)
        referring.forEach { strings.handleContentChange(it, newName) }
    }

    /** The IDE comes for a declaration to the target the platform stands for it; the string its
     *  name is written in is what gets renamed. */
    override fun substituteElementToRename(element: PsiElement, editor: Editor?): PsiElement? = declarationBehind(element)

    /** The references of the names that refer to [declaration] in the project's description files. */
    private fun namesReferringTo(declaration: LuaString): List<PsiReference> {
        val text = nameIn(declaration) ?: return emptyList()
        val names = ArrayList<PsiReference>()
        XMakeDeclaredNames.visitDescriptionFiles(declaration) { _, file ->
            for (string in PsiTreeUtil.findChildrenOfType(file, LuaString::class.java)) {
                if (nameIn(string) != text) continue
                val content = LuaStaticStringLiterals.exactUnescapedStaticContentRange(string) ?: continue
                file.findReferenceAt(string.textRange.startOffset + content.startOffset)?.let { reference ->
                    if (reference.isReferenceTo(declaration)) names += reference
                }
            }
            false
        }
        return names
    }

    private fun nameIn(string: LuaString): String? = LuaStaticStringLiterals.exactUnescapedStaticContentText(string)

    /** The string the name is declared in: the element itself, or the target the platform stands
     *  for it when the caret is on the declaration. */
    private fun declarationBehind(element: PsiElement): LuaString? = when (element) {
        is PomTargetPsiElement -> (element.target as? ManipulatableTarget)?.navigationElement?.let(XMakeDeclaredNames::declarationNameAround)
        else -> XMakeDeclaredNames.declarationNameAround(element)
    }
}
