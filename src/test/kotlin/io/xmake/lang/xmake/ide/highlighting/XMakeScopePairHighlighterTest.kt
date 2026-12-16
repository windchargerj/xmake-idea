package io.xmake.lang.xmake.ide.highlighting

import io.xmake.lang.xmake.analysis.lookup.projectScopeKinds

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.colors.CodeInsightColors
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.PlatformTestUtil
import io.xmake.lang.XMakeTestCase

/** The calls that open and close a scope light up like a matched brace when the caret is on
 *  either, and nothing lights up anywhere else. */
class XMakeScopePairHighlighterTest : XMakeTestCase() {

    private val text = """
        target("core")
            set_kind("binary")
        target_end()
    """.trimIndent()

    fun testTheCaretOnAScopeCallHighlightsBothEnds() {
        configureXMakeLua(text)
        val highlighter = highlighter()
        highlighter.attach(myFixture.editor)

        myFixture.editor.caretModel.moveToOffset(text.indexOf("target_end") + 3)
        assertEquals(listOf(rangeOf("target"), rangeOf("target_end")), matchedScopes())

        myFixture.editor.caretModel.moveToOffset(text.indexOf("target") + 2)
        assertEquals(listOf(rangeOf("target"), rangeOf("target_end")), matchedScopes())

        myFixture.editor.caretModel.moveToOffset(text.indexOf("set_kind") + 2)
        assertTrue(matchedScopes().isEmpty())
    }

    /** Typing changes the document before the PSI behind it is committed. The pair goes with the
     *  document and comes back with the commit, without waiting for the caret to move. */
    fun testTypingKeepsBothEndsHighlighted() {
        configureXMakeLua(text)
        val highlighter = highlighter()
        highlighter.attach(myFixture.editor)

        myFixture.editor.caretModel.moveToOffset(text.indexOf("target_end") + 3)
        assertEquals(listOf(rangeOf("target"), rangeOf("target_end")), matchedScopes())

        WriteCommandAction.runWriteCommandAction(project) {
            myFixture.editor.document.insertString(text.length, "\n")
        }
        PsiDocumentManager.getInstance(project).commitDocument(myFixture.editor.document)

        assertEquals(listOf(rangeOf("target"), rangeOf("target_end")), matchedScopes())
    }

    /** A disposed highlighter leaves the editor alone. */
    fun testADisposedHighlighterFollowsTheCaretNoLonger() {
        configureXMakeLua(text)
        val highlighter = highlighter()
        highlighter.attach(myFixture.editor)

        Disposer.dispose(highlighter)
        myFixture.editor.caretModel.moveToOffset(text.indexOf("target") + 2)

        assertTrue(matchedScopes().isEmpty())
    }

    /** The pair is read from the scope model, and the scope model reads the catalog. The
     *  catalog answers after the file is open: `xpack` becomes a scope then, and the pair
     *  follows without a move of the caret. */
    fun testAnotherCatalogAnswerRedrawsThePairWithoutAMoveOfTheCaret() {
        val xpack = """
            xpack("demo")
                set_version("1.0")
            xpack_end()
        """.trimIndent()
        configureXMakeLua(xpack)
        val highlighter = highlighter()
        highlighter.attach(myFixture.editor)

        myFixture.editor.caretModel.moveToOffset(xpack.indexOf("xpack_end") + 3)
        assertTrue("xpack is no scope until the project's xmake says so", matchedScopes(myFixture.editor).isEmpty())

        publishXMakeApis(recordedApis { it.copy(projectScopeKinds = it.projectScopeKinds + "xpack") })
        assertTrue("the answer alone moves no caret and changes no document", matchedScopes(myFixture.editor).isEmpty())

        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertEquals(
            listOf(rangeOf(xpack, "xpack"), rangeOf(xpack, "xpack_end")),
            matchedScopes(myFixture.editor),
        )
    }

    /** A file split in two editors has a caret in each. Each editor shows the pair of its own
     *  caret and nothing of the other's. */
    fun testEachEditorOfTheFileShowsThePairOfItsOwnCaret() {
        configureXMakeLua(text)
        val highlighter = highlighter()
        highlighter.attach(myFixture.editor)
        val second = EditorFactory.getInstance().createEditor(myFixture.editor.document, project)
        Disposer.register(testRootDisposable) { EditorFactory.getInstance().releaseEditor(second) }
        highlighter.attach(second, myFixture.file.virtualFile)

        myFixture.editor.caretModel.moveToOffset(text.indexOf("target_end") + 3)
        assertEquals(listOf(rangeOf(text, "target"), rangeOf(text, "target_end")), matchedScopes(myFixture.editor))
        assertTrue("the other editor's caret is on nothing", matchedScopes(second).isEmpty())

        second.caretModel.moveToOffset(text.indexOf("target") + 2)
        assertEquals(listOf(rangeOf(text, "target"), rangeOf(text, "target_end")), matchedScopes(second))
        assertEquals("the first editor keeps its own", 2, matchedScopes(myFixture.editor).size)
    }

    /** The highlighter of this test alone. The project keeps one service across the tests of
     *  this class, and one test disposes the one it gets. */
    private fun highlighter(): XMakeScopePairHighlighter =
        XMakeScopePairHighlighter(project).also { Disposer.register(testRootDisposable, it) }

    private fun matchedScopes(editor: Editor = myFixture.editor): List<TextRange> =
        editor.markupModel.allHighlighters
            .filter { it.textAttributesKey == CodeInsightColors.MATCHED_BRACE_ATTRIBUTES }
            .map { it.textRange }
            .sortedBy { it.startOffset }

    private fun rangeOf(name: String): TextRange = rangeOf(text, name)

    private fun rangeOf(source: String, name: String): TextRange {
        val start = source.indexOf(name)
        return TextRange(start, start + name.length)
    }
}
