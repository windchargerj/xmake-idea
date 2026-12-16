package io.xmake.lang.xmake.ide.documentation

import com.intellij.codeInsight.documentation.DocumentationHintEditorPane
import com.intellij.codeInsight.documentation.DocumentationHtmlUtil
import com.intellij.codeInsight.documentation.DocumentationManager
import com.intellij.codeInsight.documentation.DocumentationScrollPane
import com.intellij.codeInsight.documentation.getDefaultFontSize
import com.intellij.openapi.util.Disposer
import com.intellij.ui.scale.JBUIScale
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.analysis.arguments.ArgumentCatalog
import io.xmake.lang.xmake.analysis.project.xmakeAnalysis
import javax.swing.JLabel

class XMakeApiDocumentationLayoutTest : XMakeTestCase() {

    fun testEveryPageAsksForLessWidthThanThePopupGivesIt() {
        // Our compactness budget in logical pixels. The IDE can open a wider popup.
        val budget = JBUIScale.scale(620)
        for (name in PAGES) {
            val width = documentationPane(name).preferredSize.width
            assertTrue("$name: quick documentation requests ${width}px, budget ${budget}px", width in 1..budget)
        }
    }

    fun testPagesFitBesideCompletionWithoutHorizontalScrolling() {
        val width = JBUIScale.scale(DocumentationHtmlUtil.lookupDocPopupWidth)
        for (name in PAGES) {
            val pane = documentationPane(name)
            pane.setSize(width, pane.preferredSize.height)
            pane.doLayout()
            val viewport = pane.viewport
            viewport.doLayout()

            val available = viewport.extentSize.width
            val required = viewport.view.preferredSize.width
            assertTrue("$name: content needs ${required}px in a ${available}px viewport", required in 1..available)
        }
    }

    // Quick documentation packs the definition and wraps prose. A plain Swing editor's
    // preferred width measures the longest unwrapped line using its own HTML stylesheet.
    private fun documentationPane(name: String): DocumentationScrollPane {
        val api = requireNotNull(project.xmakeAnalysis.catalog.findByFullName(name)) { "Missing test API: $name" }
        val target = XMakeApiDocumentationTarget(api, ArgumentCatalog.installedVersion(project), project)
        val pane = DocumentationScrollPane()
        val editor = DocumentationHintEditorPane(project, DocumentationScrollPane.keyboardActions(pane)) { null }
        Disposer.register(testRootDisposable, editor)
        pane.setViewportView(editor, JLabel().apply { isVisible = false })
        editor.applyFontProps(getDefaultFontSize())
        editor.text = DocumentationManager.decorate(target.buildHtml(), null, null)
        return pane
    }

    private companion object {
        val PAGES = listOf("target.set_kind", "add_requires", "get_config", "target.add_files")
    }
}
