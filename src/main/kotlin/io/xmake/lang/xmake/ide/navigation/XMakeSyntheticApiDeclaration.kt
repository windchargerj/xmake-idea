package io.xmake.lang.xmake.ide.navigation

import com.intellij.lang.Language
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiNameIdentifierOwner
import com.intellij.psi.impl.FakePsiElement
import com.intellij.util.IncorrectOperationException
import io.xmake.lang.lua.psi.LuaIdentifier

class XMakeSyntheticApiDeclaration internal constructor(
    private val backingIdentifier: LuaIdentifier,
    val fullName: String,
    private val generation: Long,
    private val isGenerationCurrent: (Long) -> Boolean
) : FakePsiElement(), PsiNameIdentifierOwner {

    override fun getNameIdentifier(): PsiElement = this

    override fun getName(): String = backingIdentifier.name

    @Throws(IncorrectOperationException::class)
    override fun setName(name: String): PsiElement =
        throw IncorrectOperationException("Cannot rename synthetic API declaration")

    override fun getParent(): PsiElement? = backingIdentifier.parent

    override fun getContainingFile(): PsiFile = backingIdentifier.containingFile

    override fun getTextRange(): TextRange = backingIdentifier.textRange

    override fun getTextOffset(): Int = backingIdentifier.textOffset

    override fun getTextLength(): Int = backingIdentifier.textLength

    override fun getText(): String = backingIdentifier.text

    override fun getLanguage(): Language = backingIdentifier.language

    override fun getNavigationElement(): PsiElement = backingIdentifier

    override fun isValid(): Boolean =
        backingIdentifier.isValid && isGenerationCurrent(generation)

    override fun isWritable(): Boolean = false

    override fun isEquivalentTo(another: PsiElement?): Boolean =
        another is XMakeSyntheticApiDeclaration &&
            isValid &&
            another.isValid &&
            manager === another.manager &&
            fullName == another.fullName &&
            generation == another.generation

    override fun toString(): String = "XMakeSyntheticApiDeclaration($fullName)"
}
