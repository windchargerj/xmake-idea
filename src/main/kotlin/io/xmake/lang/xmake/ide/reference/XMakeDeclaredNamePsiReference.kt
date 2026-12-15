package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.ElementManipulators
import com.intellij.psi.PsiElement
import com.intellij.util.IncorrectOperationException
import io.xmake.lang.lua.psi.LuaString

internal class XMakeDeclaredNamePsiReference(
    element: PsiElement,
    string: LuaString
) : XMakeStringPsiReference(element, string) {

    override fun resolve(): PsiElement? = XMakeDeclaredNameReferenceResolver.resolve(string)

    override fun isReferenceTo(element: PsiElement): Boolean {
        val resolved = resolve()
        return resolved != null && resolved.manager === element.manager && resolved.isEquivalentTo(element)
    }

    override fun handleElementRename(newElementName: String): PsiElement =
        ElementManipulators.getManipulator(string).handleContentChange(string, newElementName) ?: referenceElement

    override fun bindToElement(element: PsiElement): PsiElement =
        throw IncorrectOperationException("Rebinding a declared name is not supported yet")

    override fun getVariants(): Array<Any> = emptyArray()
}
