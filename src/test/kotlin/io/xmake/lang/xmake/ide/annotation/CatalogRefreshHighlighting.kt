package io.xmake.lang.xmake.ide.annotation

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import io.xmake.lang.test.dsl.HighlightingView
import io.xmake.lang.xmake.catalog.XMakeCatalogListener
import io.xmake.lang.xmake.language.xmakeCatalogSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame

/** The fake publishes the new catalog and tells its listeners. Production's refreshFromDump
 *  also restarts the daemon after publication. Check the cached analysis before that restart. */
internal fun CodeInsightTestFixture.highlightAfterCatalogChange(
    publish: () -> Unit,
    checkAnalysis: () -> Unit,
): HighlightingView {
    val document = editor.document
    val stamp = document.modificationStamp
    val source = project.xmakeCatalogSource
    var changes = 0
    val listener = XMakeCatalogListener { changes++ }
    source.addCatalogListener(listener)
    try {
        publish()
    } finally {
        source.removeCatalogListener(listener)
    }
    assertEquals("Expected one catalog change", 1, changes)
    checkAnalysis()

    DaemonCodeAnalyzer.getInstance(project).restart("Xmake catalog refreshed")
    val infos = doHighlighting()
    assertSame(document, editor.document)
    assertEquals(stamp, document.modificationStamp)
    return HighlightingView(document.text, caretOffset, infos)
}
