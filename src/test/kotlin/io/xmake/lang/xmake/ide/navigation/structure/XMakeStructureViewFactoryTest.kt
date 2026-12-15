package io.xmake.lang.xmake.ide.navigation.structure

import com.intellij.ide.structureView.TreeBasedStructureViewBuilder
import com.intellij.openapi.fileTypes.PlainTextLanguage
import com.intellij.psi.PsiFileFactory
import io.xmake.lang.XMakeTestCase

class XMakeStructureViewFactoryTest : XMakeTestCase() {

    fun testFactoryBuildsOnlyTheXmakeDomainStructureModel() {
        val factory = XMakeStructureViewFactory()
        code { "target(\"demo\")\ntarget_end()" }.editor {
            val builder = factory.getStructureViewBuilder(file)
            assertTrue(builder is TreeBasedStructureViewBuilder)
            assertTrue(
                (builder as TreeBasedStructureViewBuilder).createStructureViewModel(editor) is
                    XMakeDomainStructureViewModel
            )
        }

        val plainFile = PsiFileFactory.getInstance(project)
            .createFileFromText("plain.txt", PlainTextLanguage.INSTANCE, "plain")
        assertNull(factory.getStructureViewBuilder(plainFile))
    }
}
