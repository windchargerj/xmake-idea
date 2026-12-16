package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.ElementManipulators
import com.intellij.psi.PsiElement
import com.intellij.util.IncorrectOperationException
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.xmake.analysis.description.project.XMakeDeclarations

internal class XMakeDeclarationReference(
    element: PsiElement,
    string: LuaString
) : XMakeStringPsiReference(element, string) {

    override fun resolve(): PsiElement? =
        XMakeQualifiedNameSyntax.contentOf(string)
            ?.let { XMakeDeclarationReferenceResolver.resolve(string) }

    override fun isReferenceTo(element: PsiElement): Boolean {
        val resolved = resolve()
        return resolved != null && resolved.manager === element.manager && resolved.isEquivalentTo(element)
    }

    override fun handleElementRename(newElementName: String): PsiElement {
        require(XMakeQualifiedNameSyntax.isValidShortName(newElementName)) {
            "'$newElementName' is not a valid declared-name short name"
        }
        val content = XMakeDeclarations.renamedReferenceContent(string, newElementName) ?: newElementName
        return ElementManipulators.getManipulator(string).handleContentChange(string, content) ?: referenceElement
    }

    override fun bindToElement(element: PsiElement): PsiElement =
        throw IncorrectOperationException("Rebinding a declared name is not supported yet")

    override fun getVariants(): Array<Any> = emptyArray()
}
