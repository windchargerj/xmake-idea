package io.xmake.lang.xmake.ide.reference

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReference
import com.intellij.psi.PsiReferenceProvider
import com.intellij.util.ProcessingContext
import io.xmake.lang.lua.psi.LuaString

internal class XMakeStringReferenceProvider(
    private val isReferenceCandidate: (LuaString) -> Boolean,
    private val referenceFactory: (element: PsiElement, string: LuaString) -> PsiReference,
) : PsiReferenceProvider() {

    override fun getReferencesByElement(
        element: PsiElement,
        context: ProcessingContext
    ): Array<PsiReference> {
        val string = element.parent as? LuaString ?: return PsiReference.EMPTY_ARRAY
        return if (element.text == string.text && isReferenceCandidate(string)) {
            arrayOf(referenceFactory(element, string))
        } else {
            PsiReference.EMPTY_ARRAY
        }
    }
}
