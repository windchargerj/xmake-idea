package io.xmake.lang.lua.editor.reference

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReference
import io.xmake.lang.lua.psi.LuaIdentifier

internal abstract class LuaPsiReference protected constructor(
    protected val identifier: LuaIdentifier
) : PsiReference {

    final override fun getElement(): LuaIdentifier = identifier

    final override fun getRangeInElement(): TextRange = TextRange.create(0, identifier.textLength)

    final override fun getCanonicalText(): String = identifier.name

    abstract override fun resolve(): PsiElement?

    abstract override fun isReferenceTo(element: PsiElement): Boolean

    abstract override fun handleElementRename(newElementName: String): PsiElement

    abstract override fun bindToElement(element: PsiElement): PsiElement

    final override fun isSoft(): Boolean = true

    final override fun getVariants(): Array<Any> = emptyArray()
}
