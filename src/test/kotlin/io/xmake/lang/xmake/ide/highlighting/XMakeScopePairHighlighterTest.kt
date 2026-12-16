package io.xmake.lang.xmake.ide.highlighting

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.EditorKind
import com.intellij.openapi.editor.colors.CodeInsightColors
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.PlatformTestUtil
import io.xmake.lang.XMakeTestCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job

class XMakeScopePairHighlighterTest : XMakeTestCase() {

    private val text = """
        target("core")
            set_kind("binary")
        target_end()
    """.trimIndent()

    private val targetPair = listOf(rangeOf(text, "target"), rangeOf(text, "target_end"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun testTheCaretOnAScopeCallHighlightsBothEnds() {
        configureXMakeLua(text)
        highlighter().attach(myFixture.editor)
        val caret = myFixture.editor.caretModel

        caret.moveToOffset(text.indexOf("target_end") + 3)
        assertHighlights(targetPair)
        caret.moveToOffset(text.indexOf("target") + 2)
        assertHighlights(targetPair)
        caret.moveToOffset(text.indexOf("set_kind") + 2)
        assertHighlights(emptyList())
    }

    fun testRapidMovesOnlyShowTheLastPair() {
        val source = "$text\noption(\"debug\")\noption_end()"
        configureXMakeLua(source)
        highlighter().attach(myFixture.editor)
        val caret = myFixture.editor.caretModel
        caret.moveToOffset(text.indexOf("target_end"))
        caret.moveToOffset(text.indexOf("binary"))
        caret.moveToOffset(rangeOf(source, "option").endOffset)
        assertHighlights(listOf(rangeOf(source, "option"), rangeOf(source, "option_end")))
    }

    fun testTypingKeepsBothEndsHighlighted() {
        configureXMakeLua(text)
        highlighter().attach(myFixture.editor)
        val editor = myFixture.editor
        editor.caretModel.moveToOffset(text.indexOf("target_end") + 3)
        assertHighlights(targetPair)

        WriteCommandAction.runWriteCommandAction(project) {
            editor.document.insertString(text.length, "\n")
            assertTrue(matchedScopes(editor).isEmpty())
        }
        PsiDocumentManager.getInstance(project).commitDocument(editor.document)
        assertHighlights(targetPair)
    }

    fun testOnlyTheLatestCaretAndCommittedOffsetsAreHighlighted() {
        configureXMakeLua(text)
        val editor = myFixture.editor
        highlighter().attach(editor)
        editor.caretModel.moveToOffset(2)
        assertHighlights(targetPair)

        WriteCommandAction.runWriteCommandAction(project) {
            editor.document.insertString(0, "-- header\n")
            editor.document.insertString(0, "\n")
            editor.caretModel.moveToOffset(editor.document.text.indexOf("binary"))
            assertTrue(matchedScopes(editor).isEmpty())
        }
        PsiDocumentManager.getInstance(project).commitDocument(editor.document)
        assertHighlights(emptyList())
        editor.caretModel.moveToOffset(editor.document.text.indexOf("target_end"))
        val edited = editor.document.text
        assertHighlights(listOf(rangeOf(edited, "target"), rangeOf(edited, "target_end")))
    }

    fun testADisposedHighlighterFollowsTheCaretNoLonger() {
        configureXMakeLua(text)
        val highlighter = highlighter()
        val editor = myFixture.editor
        editor.caretModel.moveToOffset(2)
        highlighter.attach(editor)
        assertHighlights(targetPair)

        WriteCommandAction.runWriteCommandAction(project) {
            editor.document.insertString(text.length, "\n")
            Disposer.dispose(highlighter)
        }
        PsiDocumentManager.getInstance(project).commitDocument(editor.document)
        editor.caretModel.moveToOffset(text.indexOf("target_end"))
        assertHighlights(emptyList())
    }

    fun testCatalogChangesAddAndRemoveThePairWithoutMovingTheCaret() {
        val xpack = """
            xpack("demo")
                set_version("1.0")
            xpack_end()
        """.trimIndent()
        configureXMakeLua(xpack)
        highlighter().attach(myFixture.editor)
        myFixture.editor.caretModel.moveToOffset(xpack.indexOf("xpack_end") + 3)
        assertHighlights(emptyList())

        val offset = myFixture.editor.caretModel.offset
        val stamp = myFixture.editor.document.modificationStamp
        publishXMakeApis(recordedApis { it.copy(projectScopeKinds = it.projectScopeKinds + "xpack") })
        assertTrue(matchedScopes(myFixture.editor).isEmpty())
        assertHighlights(listOf(rangeOf(xpack, "xpack"), rangeOf(xpack, "xpack_end")))
        publishXMakeApis(recordedApis())
        assertHighlights(emptyList())
        assertEquals(offset, myFixture.editor.caretModel.offset)
        assertEquals(stamp, myFixture.editor.document.modificationStamp)
    }

    fun testReleasingOneSplitLeavesTheOtherEditorAttached() {
        configureXMakeLua(text)
        val highlighter = highlighter()
        val editor = myFixture.editor
        highlighter.attach(editor)
        val factory = EditorFactory.getInstance()
        val second = factory.createEditor(editor.document, project, EditorKind.MAIN_EDITOR)
        try {
            second.caretModel.moveToOffset(text.indexOf("binary"))
            editor.caretModel.moveToOffset(text.indexOf("target_end") + 3)
            assertHighlights(targetPair, editor)
            assertHighlights(emptyList(), second)

            second.caretModel.moveToOffset(2)
            assertHighlights(targetPair, second)
            assertHighlights(targetPair, editor)
        } finally {
            factory.releaseEditor(second)
        }
        editor.caretModel.moveToOffset(1)
        assertHighlights(targetPair, editor)
    }

    private fun highlighter(): XMakeScopePairHighlighter {
        Disposer.register(testRootDisposable) { scope.cancel() }
        return XMakeScopePairHighlighter(project, scope).also { Disposer.register(testRootDisposable, it) }
    }

    private fun assertHighlights(expected: List<TextRange>, editor: Editor = myFixture.editor) {
        // Wait for negative results too. Clearing the previous marks is synchronous.
        PlatformTestUtil.waitWithEventsDispatching(
            "scope pair lookup",
            { scope.coroutineContext.job.children.none() },
            10,
        )
        assertEquals(expected, matchedScopes(editor))
    }

    private fun matchedScopes(editor: Editor): List<TextRange> =
        editor.markupModel.allHighlighters
            .filter { it.textAttributesKey == CodeInsightColors.MATCHED_BRACE_ATTRIBUTES }
            .map { it.textRange }
            .sortedBy { it.startOffset }

    private fun rangeOf(source: String, name: String): TextRange =
        TextRange.from(source.indexOf(name), name.length)
}
