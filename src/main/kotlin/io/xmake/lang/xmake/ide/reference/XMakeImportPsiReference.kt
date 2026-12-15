package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.PsiElement
import com.intellij.util.IncorrectOperationException
import io.xmake.lang.lua.psi.LuaString

/** The module path of `import("...")`: a reference to what xmake finds for it. Module paths
 *  complete on their own, so the reference offers no variants. */
internal class XMakeImportPsiReference(
    element: PsiElement,
    string: LuaString
) : XMakeStringPsiReference(element, string) {

    override fun resolve(): PsiElement? = XMakeImportReferenceResolver.resolve(string)

    override fun isReferenceTo(element: PsiElement): Boolean =
        resolve()?.navigationElement === element.navigationElement

    override fun handleElementRename(newElementName: String): PsiElement =
        throw IncorrectOperationException("Renaming a module path is not supported yet")

    override fun bindToElement(element: PsiElement): PsiElement =
        throw IncorrectOperationException("Rebinding a module path is not supported yet")

    override fun getVariants(): Array<Any> = emptyArray()
}
