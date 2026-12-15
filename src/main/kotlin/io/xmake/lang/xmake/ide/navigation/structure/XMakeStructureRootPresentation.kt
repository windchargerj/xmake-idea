package io.xmake.lang.xmake.ide.navigation.structure

import com.intellij.navigation.ItemPresentation
import com.intellij.psi.PsiFile
import io.xmake.icons.XMakeIcons
import javax.swing.Icon

class XMakeStructureRootPresentation(val element: PsiFile) : ItemPresentation {
    override fun getIcon(unused: Boolean): Icon {
        return XMakeIcons.XMAKE
    }

    override fun getPresentableText(): String {
        return element.virtualFile.nameWithoutExtension
    }

    override fun getLocationString(): String =
        element.virtualFile?.parent?.path.orEmpty()
}
