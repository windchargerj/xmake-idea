package io.xmake.lang.xmake.analysis.context

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.SmartPsiElementPointer

internal class PsiScriptContextRegion private constructor(
    val range: TextRange,
    private val pointer: SmartPsiElementPointer<PsiElement>,
) {
    fun resolve(): PsiElement? = pointer.element?.takeIf { it.isValid }

    companion object {
        fun from(range: TextRange, element: PsiElement): PsiScriptContextRegion =
            PsiScriptContextRegion(
                range = range,
                pointer = SmartPointerManager.getInstance(element.project).createSmartPsiElementPointer(element),
            )
    }
}
