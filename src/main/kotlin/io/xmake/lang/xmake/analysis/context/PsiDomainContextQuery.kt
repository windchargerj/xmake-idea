package io.xmake.lang.xmake.analysis.context

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile

internal object PsiDomainContextQuery {

    fun stateAt(element: PsiElement): DomainState =
        PsiDomainModelCache.read {
            PsiDomainModelCache.modelInternal(element.containingFile).stateAt(offsetOf(element))
        }

    fun stateAt(file: PsiFile, offset: Int): DomainState =
        PsiDomainModelCache.read {
            PsiDomainModelCache.modelInternal(file).stateAt(offset.coerceIn(0, file.textLength))
        }

    fun regions(file: PsiFile): List<DomainRegion> =
        PsiDomainModelCache.read { PsiDomainModelCache.modelInternal(file).regions }

    fun enclosingConfigurationRegion(element: PsiElement): DomainRegion? =
        PsiDomainModelCache.read {
            PsiDomainModelCache.modelInternal(element.containingFile)
                .enclosingConfigurationRegion(offsetOf(element))
        }

    private fun offsetOf(element: PsiElement): Int =
        element.textRange.startOffset
}
