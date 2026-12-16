package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.PsiElement
import com.intellij.refactoring.listeners.RefactoringElementListener
import com.intellij.refactoring.rename.RenamePsiElementProcessor
import com.intellij.usageView.UsageInfo
import com.intellij.util.IncorrectOperationException
import com.intellij.util.containers.MultiMap
import io.xmake.lang.lua.analysis.LuaWrites
import io.xmake.lang.lua.psi.LuaDeclarationOwners
import io.xmake.lang.lua.psi.LuaIdentifierRoles
import io.xmake.lang.xmake.analysis.description.project.DescriptionModel
import io.xmake.lang.xmake.language.XMakeFile

/** A shared call has no single reference target. Renaming just one of its declarations
 *  would silently change which function runs on a later invocation. */
class XMakeAmbiguousFunctionRenameProcessor : RenamePsiElementProcessor() {

    override fun canProcessElement(element: PsiElement): Boolean {
        val declaration = LuaDeclarationOwners.nameIdentifier(element) ?: return false
        if (!declaration.isValid || !LuaIdentifierRoles.isNameWrite(declaration)) return false
        val file = declaration.containingFile as? XMakeFile ?: return false
        val write = LuaWrites.forFile(file)[declaration] ?: return false
        return write.body != null && write.rootBinding == null && DescriptionModel.hasAmbiguousCallsFor(declaration)
    }

    override fun findExistingNameConflicts(
        element: PsiElement,
        newName: String,
        conflicts: MultiMap<PsiElement, String>,
        allRenames: Map<PsiElement, String>,
    ) {
        if (element.text != newName) conflicts.putValue(element, conflict(element))
    }

    // A user can continue past the conflict dialog. Never apply a partial rename.
    override fun renameElement(
        element: PsiElement,
        newName: String,
        usages: Array<out UsageInfo>,
        listener: RefactoringElementListener?,
    ) {
        if (element.text != newName) throw IncorrectOperationException(conflict(element))
    }

    private fun conflict(element: PsiElement): String =
        "Cannot rename '${element.text}' because the same call can invoke different functions"
}
