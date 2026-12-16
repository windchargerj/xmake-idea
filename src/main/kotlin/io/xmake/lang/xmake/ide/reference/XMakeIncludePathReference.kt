package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiPolyVariantReference
import com.intellij.psi.ResolveResult
import com.intellij.util.IncorrectOperationException
import io.xmake.lang.lua.psi.LuaString

/** A path of `includes(...)`: one reference to every file xmake loads for it. */
internal class XMakeIncludePathReference(
    element: PsiElement,
    string: LuaString
) : XMakeStringPsiReference(element, string), PsiPolyVariantReference {

    /** The first of the files in path order; [multiResolve] has all of them. */
    override fun resolve(): PsiFile? = multiResolve(false).firstOrNull()?.element as? PsiFile

    override fun multiResolve(incompleteCode: Boolean): Array<ResolveResult> =
        XMakeIncludeReferenceResolver.resolveAll(string)
            .map(::IncludeTarget)
            .toTypedArray()

    override fun isReferenceTo(element: PsiElement): Boolean =
        multiResolve(false).any { result ->
            val resolved = result.element as? PsiFile
            resolved != null &&
                resolved.manager === element.manager &&
                element is PsiFile &&
                resolved.virtualFile?.url == element.virtualFile?.url
        }

    override fun handleElementRename(newElementName: String): PsiElement =
        throw IncorrectOperationException("Renaming an include path is not supported yet")

    override fun bindToElement(element: PsiElement): PsiElement =
        throw IncorrectOperationException("Rebinding an include path is not supported yet")

    override fun getVariants(): Array<Any> {
        val containingVirtualFile = referenceElement.containingFile?.virtualFile?.takeIf { it.isValid }
            ?: return emptyArray()
        val currentDirectory = containingVirtualFile.parent?.takeIf { it.isValid && it.isDirectory }
            ?: return emptyArray()

        return currentDirectory.children
            .filter { it.isValid }
            .filter { it.url != containingVirtualFile.url }
            .map { if (it.isDirectory) "${it.name}/" else it.name }
            .sorted()
            .toTypedArray()
    }
}

/** One file an include path names. */
private class IncludeTarget(private val target: PsiElement) : ResolveResult {
    override fun getElement(): PsiElement = target

    override fun isValidResult(): Boolean = target.isValid
}
