package io.xmake.lang.xmake.ide.navigation.structure

import com.intellij.navigation.ItemPresentation
import com.intellij.psi.PsiFile

class XMakeDomainStructureViewRootElement(element: PsiFile) : XMakeDomainStructureViewElement(element) {
    override fun getPresentation(): ItemPresentation {
        return XMakeStructureRootPresentation(element as PsiFile)
    }
}
