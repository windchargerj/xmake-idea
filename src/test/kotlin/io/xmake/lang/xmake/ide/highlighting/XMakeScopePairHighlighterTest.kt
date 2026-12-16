package io.xmake.lang.xmake.ide.highlighting

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.components.serviceIfCreated
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.EditorKind
import com.intellij.openapi.editor.colors.CodeInsightColors
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.replaceService
import com.intellij.testFramework.utils.coroutines.waitCoroutinesBlocking
import io.xmake.lang.XMakeTestCase
import io.xmake.project.ManualXMakeStartup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals

private val targetScript = """
    target("core")
        set_kind("binary")
    target_end()
""".trimIndent()

private val targetPair = listOf(rangeOf(targetScript, "target"), rangeOf(targetScript, "target_end"))

class XMakeScopePairHighlighterStartupTest : XMakeTestCase() {

    fun testTypingKeepsBothEndsHighlighted() {
        configureXMakeLua(targetScript)
        val editor = myFixture.editor
        editor.caretModel.moveToOffset(targetScript.indexOf("target_end") + 3)
        assertHighlights(editor, targetPair)

        WriteCommandAction.runWriteCommandAction(project) {
            editor.document.insertString(targetScript.length, "\n")
            assertTrue(matchedScopes(editor).isEmpty())
        }
        PsiDocumentManager.getInstance(project).commitDocument(editor.document)
        assertHighlights(editor, targetPair)
    }
}

class XMakeScopePairHighlighterTest : XMakeTestCase() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val serviceLifetime = Disposer.newDisposable()

    // The startup activity would otherwise install a second set of editor listeners.
    override fun getProjectDescriptor(): LightProjectDescriptor = ManualXMakeStartup

    override fun setUp() {
        super.setUp()
        // Keep the lookup scope alive through the disposal test so cancellation can't hide a leaked listener.
        Disposer.register(testRootDisposable) { scope.cancel() }
        Disposer.register(testRootDisposable, serviceLifetime)
        assertNull("Highlighter already started", project.serviceIfCreated<XMakeScopePairHighlighter>())
        val highlighter = XMakeScopePairHighlighter(project, scope)
        // registerOrReplaceServiceInstance would first create the default light service via getService().
        project.replaceService(XMakeScopePairHighlighter::class.java, highlighter, serviceLifetime)
        assertSame(highlighter, project.service<XMakeScopePairHighlighter>())
    }

    fun testTheCaretOnAScopeCallHighlightsBothEnds() {
        configureXMakeLua(targetScript)
        val caret = myFixture.editor.caretModel

        caret.moveToOffset(targetScript.indexOf("target_end") + 3)
        assertHighlights(myFixture.editor, targetPair)
        caret.moveToOffset(targetScript.indexOf("target") + 2)
        assertHighlights(myFixture.editor, targetPair)
        caret.moveToOffset(targetScript.indexOf("set_kind") + 2)
        assertNoHighlights()
    }

    fun testRapidMovesOnlyShowTheLastPair() {
        val source = "$targetScript\noption(\"debug\")\noption_end()"
        configureXMakeLua(source)
        val caret = myFixture.editor.caretModel
        caret.moveToOffset(targetScript.indexOf("target_end"))
        caret.moveToOffset(targetScript.indexOf("binary"))
        caret.moveToOffset(rangeOf(source, "option").endOffset)
        val optionPair = listOf(rangeOf(source, "option"), rangeOf(source, "option_end"))
        assertHighlights(myFixture.editor, optionPair)
        // Earlier lookups must not overwrite the final pair even if they finish later.
        waitCoroutinesBlocking(scope)
        assertEquals(optionPair, matchedScopes(myFixture.editor))
    }

    fun testOnlyTheLatestCaretAndCommittedOffsetsAreHighlighted() {
        configureXMakeLua(targetScript)
        val editor = myFixture.editor
        editor.caretModel.moveToOffset(2)
        assertHighlights(editor, targetPair)

        WriteCommandAction.runWriteCommandAction(project) {
            editor.document.insertString(0, "-- header\n")
            editor.document.insertString(0, "\n")
            editor.caretModel.moveToOffset(editor.document.text.indexOf("binary"))
            assertTrue(matchedScopes(editor).isEmpty())
        }
        PsiDocumentManager.getInstance(project).commitDocument(editor.document)
        assertNoHighlights()
        editor.caretModel.moveToOffset(editor.document.text.indexOf("target_end"))
        val edited = editor.document.text
        assertHighlights(editor, listOf(rangeOf(edited, "target"), rangeOf(edited, "target_end")))
    }

    fun testADisposedHighlighterFollowsTheCaretNoLonger() {
        configureXMakeLua(targetScript)
        val editor = myFixture.editor
        editor.caretModel.moveToOffset(2)
        assertHighlights(editor, targetPair)

        WriteCommandAction.runWriteCommandAction(project) {
            editor.document.insertString(targetScript.length, "\n")
            Disposer.dispose(serviceLifetime)
        }
        PsiDocumentManager.getInstance(project).commitDocument(editor.document)
        assertNoHighlights()
        editor.caretModel.moveToOffset(targetScript.indexOf("target_end"))
        assertNoHighlights()
    }

    fun testCatalogChangesAddAndRemoveThePairWithoutMovingTheCaret() {
        val xpack = """
            xpack("demo")
                set_version("1.0")
            xpack_end()
        """.trimIndent()
        configureXMakeLua(xpack)
        myFixture.editor.caretModel.moveToOffset(xpack.indexOf("xpack_end") + 3)
        assertNoHighlights()

        val offset = myFixture.editor.caretModel.offset
        val stamp = myFixture.editor.document.modificationStamp
        publishXMakeApis(recordedApis { it.copy(projectScopeKinds = it.projectScopeKinds + "xpack") })
        assertTrue(matchedScopes(myFixture.editor).isEmpty())
        assertHighlights(myFixture.editor, listOf(rangeOf(xpack, "xpack"), rangeOf(xpack, "xpack_end")))
        publishXMakeApis(recordedApis())
        assertNoHighlights()
        assertEquals(offset, myFixture.editor.caretModel.offset)
        assertEquals(stamp, myFixture.editor.document.modificationStamp)
    }

    fun testReleasingOneSplitLeavesTheOtherEditorAttached() {
        configureXMakeLua(targetScript)
        val editor = myFixture.editor
        val factory = EditorFactory.getInstance()
        val second = factory.createEditor(editor.document, project, EditorKind.MAIN_EDITOR)
        try {
            second.caretModel.moveToOffset(targetScript.indexOf("binary"))
            editor.caretModel.moveToOffset(targetScript.indexOf("target_end") + 3)
            assertHighlights(editor, targetPair)
            assertNoHighlights(second)

            second.caretModel.moveToOffset(2)
            assertHighlights(second, targetPair)
            assertHighlights(editor, targetPair)
        } finally {
            factory.releaseEditor(second)
        }
        editor.caretModel.moveToOffset(targetScript.indexOf("set_kind") + 2)
        assertNoHighlights(editor)
        editor.caretModel.moveToOffset(1)
        assertHighlights(editor, targetPair)
    }

    private fun assertNoHighlights(editor: Editor = myFixture.editor) {
        // Clearing is synchronous. A pending lookup could still paint a pair.
        waitCoroutinesBlocking(scope)
        assertEquals(emptyList<TextRange>(), matchedScopes(editor))
    }
}

private fun assertHighlights(editor: Editor, expected: List<TextRange>) {
    PlatformTestUtil.waitWithEventsDispatching(
        {
            val committed = editor.project?.let { PsiDocumentManager.getInstance(it).isCommitted(editor.document) }
            "Expected $expected, matchedScopes(editor)=${matchedScopes(editor)}, " +
                "caret=${editor.caretModel.offset}, stamp=${editor.document.modificationStamp}, committed=$committed"
        },
        { matchedScopes(editor) == expected },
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
