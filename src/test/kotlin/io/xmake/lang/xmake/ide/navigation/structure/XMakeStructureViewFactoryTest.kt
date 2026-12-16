package io.xmake.lang.xmake.ide.navigation.structure

import com.intellij.ide.structureView.TreeBasedStructureViewBuilder
import com.intellij.lang.LanguageStructureViewBuilder
import com.intellij.openapi.fileTypes.PlainTextLanguage
import com.intellij.openapi.util.Disposer
import com.intellij.psi.PsiFileFactory
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeLanguage

class XMakeStructureViewFactoryTest : XMakeTestCase() {

    fun testRegisteredFactoryShowsTargetsAndRejectsPlainText() {
        val factory = requireNotNull(LanguageStructureViewBuilder.INSTANCE.forLanguage(XMakeLanguage))
        code { "target(\"demo\")\ntarget_end()" }.editor {
            val builder = factory.getStructureViewBuilder(file)
            require(builder is TreeBasedStructureViewBuilder)
            val model = builder.createStructureViewModel(editor)
            try {
                assertSame(file, model.root.value)
                val target = model.root.children.single().presentation
                assertEquals("Target", target.presentableText)
                assertEquals("demo", target.locationString)
            } finally {
                Disposer.dispose(model)
            }
        }

        val plainFile = PsiFileFactory.getInstance(project)
            .createFileFromText("plain.txt", PlainTextLanguage.INSTANCE, "plain")
        assertNull(factory.getStructureViewBuilder(plainFile))
    }
}
