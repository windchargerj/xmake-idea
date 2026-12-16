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

    // The 2026.3 rename-history listener can query this owner after a reparse detaches
    // the identifier. A rename preserves its start offset, so we can find it in the live file.
    private val project: Project = identifier.project
    private val viewProvider: FileViewProvider? = identifier.containingFile.viewProvider
    private val identifierOffset: Int = identifier.textOffset
    private var identifier: LuaIdentifier = identifier

    override fun getNameIdentifier(): PsiElement = liveIdentifier() ?: identifier

    override fun getProject(): Project = project

    override fun getName(): String = identifier.name

    @Throws(IncorrectOperationException::class)
    override fun setName(name: String): PsiElement {
        identifier = identifier.setName(name) as LuaIdentifier
        return this
    }

    override fun getParent(): PsiElement? = liveIdentifier()?.parent

    override fun getContainingFile(): PsiFile =
        liveIdentifier()?.containingFile ?: identifier.containingFile

    private fun liveIdentifier(): LuaIdentifier? {
        val liveFile = viewProvider?.getPsi(identifier.language) ?: return null
        if (identifier.isValid && identifier.containingFile === liveFile) {
            return identifier
        }
        val leaf = liveFile.findElementAt(identifierOffset)
        return PsiTreeUtil.getParentOfType(leaf, LuaIdentifier::class.java, false)
    }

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
