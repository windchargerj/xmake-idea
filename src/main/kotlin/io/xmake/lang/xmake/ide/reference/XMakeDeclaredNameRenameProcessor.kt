package io.xmake.lang.xmake.ide.reference

import com.intellij.openapi.editor.Editor
import com.intellij.pom.PomTargetPsiElement
import com.intellij.psi.ManipulatableTarget
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiReference
import com.intellij.psi.search.SearchScope
import com.intellij.refactoring.listeners.RefactoringElementListener
import com.intellij.refactoring.rename.RenamePsiElementProcessor
import com.intellij.usageView.UsageInfo
import com.intellij.util.IncorrectOperationException
import com.intellij.util.containers.MultiMap
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.shape.LuaStaticStringLiterals
import io.xmake.lang.lua.psi.shape.LuaStringManipulator
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations.DeclarationKey

/** A declared name lives inside a Lua string. Renames preserve each site's namespace qualifier. */
class XMakeDeclaredNameRenameProcessor : RenamePsiElementProcessor() {

    private val strings = LuaStringManipulator()

    override fun canProcessElement(element: PsiElement): Boolean = renameTarget(element) != null

    override fun substituteElementToRename(element: PsiElement, editor: Editor?): PsiElement? =
        declarationBehind(element)

    private data class RenameTarget(val declaration: LuaString, val key: DeclarationKey)

    private fun renameTarget(element: PsiElement): RenameTarget? {
        val declaration = declarationBehind(element) ?: return null
        if (XMakeQualifiedNameSyntax.contentOf(declaration) == null) return null
        val key = XMakeDeclarations.keyForDeclaration(declaration) ?: return null
        if (!XMakeQualifiedNameSyntax.isValidShortName(key.name)) return null
        return RenameTarget(declaration, key)
    }

    private fun declarationBehind(element: PsiElement): LuaString? {
        val source = if (element is PomTargetPsiElement) {
            (element.target as? ManipulatableTarget)?.navigationElement ?: return null
        } else {
            element
        }
        return XMakeDeclarations.declarationStringAt(source)
    }

    override fun findReferences(
        element: PsiElement,
        scope: SearchScope,
        searchInNonJavaFiles: Boolean,
    ): Collection<PsiReference> {
        val (declaration, key) = renameTarget(element) ?: return emptyList()

        return XMakeDeclarations.resolvedReferences(declaration)
            .filter { it.key == key }
            .filter { site -> scopeContains(scope, site) }
            .mapNotNull { site ->
                val content = LuaStaticStringLiterals.exactUnescapedStaticContentRange(site.string) ?: return@mapNotNull null
                site.string.containingFile.findReferenceAt(site.string.textRange.startOffset + content.startOffset)
            }
    }

    private fun scopeContains(scope: SearchScope, site: XMakeDeclarations.ResolvedReference): Boolean {
        val file = site.string.containingFile.virtualFile ?: site.source ?: return true
        return scope.contains(file)
    }

    override fun findExistingNameConflicts(
        element: PsiElement,
        newName: String,
        conflicts: MultiMap<PsiElement, String>,
        allRenames: Map<PsiElement, String>,
    ) {
        val (declaration, key) = renameTarget(element) ?: return
        if (!XMakeQualifiedNameSyntax.isValidShortName(newName)) return

        if (XMakeDeclarations.hasNameConflict(declaration, key, newName)) {
            conflicts.putValue(element, "The project already declares ${key.kind} '$newName'")
        }
        val impact = XMakeDeclarations.renameImpact(declaration, key, newName)
        val action = "Renaming ${key.kind} '${key.name}' to '$newName'"
        for (captured in impact.captured) {
            conflicts.putValue(element, "$action would make '$captured' refer to it")
        }
        for (invalid in impact.invalidated) {
            conflicts.putValue(element, "$action would make '$invalid' no longer refer to it")
        }
        for (ambiguous in impact.ambiguous) {
            conflicts.putValue(element, "$action is ambiguous for '$ambiguous'")
        }
    }

    override fun renameElement(
        element: PsiElement,
        newName: String,
        usages: Array<out UsageInfo>,
        listener: RefactoringElementListener?,
    ) {
        val target = renameTarget(element) ?: return
        if (!XMakeQualifiedNameSyntax.isValidShortName(newName)) return

        val usageFiles = usages.mapNotNull { it.element?.containingFile }.toHashSet()
        val changes = target.changesIn(usageFiles, newName)

        // Check every quoting style before changing the first string.
        if (changes.any { !strings.holdsAsIs(listOf(it.string), it.content) }) {
            val original = LuaStaticStringLiterals.exactUnescapedStaticContentText(target.declaration)
            throw IncorrectOperationException("'$newName' cannot be written into every string holding '$original' as it is")
        }
        for (change in changes) strings.handleContentChange(change.string, change.content)
    }

    private data class StringChange(val string: LuaString, val content: String)

    /** Conflicts are project-wide. Only declarations can be edited outside the usage files,
     *  and only in the file where the rename started. */
    private fun RenameTarget.changesIn(usageFiles: Set<PsiFile>, newName: String): List<StringChange> {
        val declarationFile = declaration.containingFile
        val declarations = XMakeDeclarations.declarationSitesOf(declaration, key)
            .map { it.string }
            .filter { it.containingFile == declarationFile || it.containingFile in usageFiles }
            .map { StringChange(it, XMakeDeclarations.renamedDeclarationContent(it, newName) ?: newName) }

        val references = XMakeDeclarations.resolvedReferences(declaration)
            .filter { it.key == key && it.string.containingFile in usageFiles }
            .map { StringChange(it.string, XMakeDeclarations.renamedReferenceContent(it.string, newName) ?: newName) }

        return (declarations + references).distinctBy { it.string }
    }
}
