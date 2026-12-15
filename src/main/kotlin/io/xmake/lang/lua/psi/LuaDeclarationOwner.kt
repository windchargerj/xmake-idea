package io.xmake.lang.lua.psi

import com.intellij.lang.Language
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.psi.FileViewProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiNameIdentifierOwner
import com.intellij.psi.impl.FakePsiElement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.IncorrectOperationException

class LuaDeclarationOwner(
    identifier: LuaIdentifier
) : FakePsiElement(), PsiNameIdentifierOwner {

    // Captured at construction: the 2026.3 bundled rename-history listener reads
    // getProject() off event-data elements after the file tree has been reparsed,
    // and the inherited PsiElementBase.getProject() would walk the detached tree.
    private val project: Project = identifier.project

    // Captured for the same reason: a reparsed-away identifier no longer walks
    // the tree, and the live file is reachable only through the view provider.
    // The offset survives the reparse because a rename replaces the identifier
    // in place; the invalid element's own range does not.
    private val viewProvider: FileViewProvider? = identifier.containingFile.viewProvider
    private val identifierOffset: Int = identifier.textOffset

    // Rebound on setName so the wrapper tracks the post-rename tree instead of
    // going stale (the 2026.3 rename-history listener dereferences event-data
    // elements after the reparse).
    private var identifier: LuaIdentifier = identifier

    override fun getNameIdentifier(): PsiElement = liveIdentifier() ?: identifier

    override fun getProject(): Project = project

    override fun getName(): String = identifier.name

    @Throws(IncorrectOperationException::class)
    override fun setName(name: String): PsiElement {
        identifier = identifier.setName(name) as LuaIdentifier
        return this
    }

    // The 2026.3 bundled rename-history listener dereferences event-data
    // elements after the rename reparse, when the captured backing identifier's
    // tree is detached (parent null). Serve the live tree via the view provider.
    override fun getParent(): PsiElement? = liveIdentifier()?.parent

    override fun getContainingFile(): PsiFile =
        liveIdentifier()?.containingFile ?: identifier.containingFile

    private fun liveIdentifier(): LuaIdentifier? {
        val liveFile = viewProvider?.getPsi(identifier.language) ?: return null
        if (identifier.isValid && identifier.containingFile === liveFile) {
            return identifier
        }
        return identifierAt(liveFile, identifierOffset)
    }

    /** The identifier the live tree holds at [offset], null where it holds no identifier. */
    private fun identifierAt(liveFile: PsiFile, offset: Int): LuaIdentifier? =
        PsiTreeUtil.getParentOfType(liveFile.findElementAt(offset), LuaIdentifier::class.java, false)

    override fun getTextRange(): TextRange = identifier.textRange

    override fun getTextOffset(): Int = identifier.textOffset

    override fun getTextLength(): Int = identifier.textLength

    override fun getText(): String = identifier.text

    override fun getLanguage(): Language = identifier.language

    override fun getNavigationElement(): PsiElement = identifier

    override fun isValid(): Boolean = identifier.isValid

    override fun isWritable(): Boolean = identifier.isWritable

    override fun isEquivalentTo(another: PsiElement?): Boolean {
        if (another is LuaDeclarationOwner) {
            return identifier.manager.areElementsEquivalent(identifier, another.identifier)
        }
        return identifier.manager.areElementsEquivalent(identifier, another)
    }

    fun nameIdentifier(): LuaIdentifier = identifier

    override fun toString(): String = "LuaDeclarationOwner($name)"
}

internal object LuaDeclarationOwners {
    fun physical(identifier: LuaIdentifier): LuaDeclarationOwner =
        LuaDeclarationOwner(identifier)

    fun nameIdentifier(element: PsiElement?): LuaIdentifier? =
        when (element) {
            is LuaDeclarationOwner -> element.nameIdentifier()
            is LuaIdentifier -> element
            else -> null
        }

}
