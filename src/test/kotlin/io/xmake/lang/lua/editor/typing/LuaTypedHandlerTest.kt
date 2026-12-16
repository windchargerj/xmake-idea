package io.xmake.lang.lua.editor.typing

import com.intellij.codeInsight.CodeInsightSettings
import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegate
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.command.undo.UndoManager
import com.intellij.openapi.fileEditor.impl.text.TextEditorProvider
import com.intellij.openapi.util.Ref
import com.intellij.psi.PsiDocumentManager
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeLanguage

class LuaTypedHandlerTest : XMakeTestCase() {

    private var originalPairQuote = false
    private var originalPairBracket = false
    private var originalSmartIndent = false
    private val handler = LuaTypedHandler(XMakeLanguage.INSTANCE)

    override fun setUp() {
        super.setUp()
        val settings = CodeInsightSettings.getInstance()
        originalPairQuote = settings.AUTOINSERT_PAIR_QUOTE
        originalPairBracket = settings.AUTOINSERT_PAIR_BRACKET
        originalSmartIndent = settings.SMART_INDENT_ON_ENTER
        settings.AUTOINSERT_PAIR_QUOTE = true
        settings.AUTOINSERT_PAIR_BRACKET = true
        settings.SMART_INDENT_ON_ENTER = true
    }

    override fun tearDown() {
        try {
            CodeInsightSettings.getInstance().AUTOINSERT_PAIR_QUOTE = originalPairQuote
            CodeInsightSettings.getInstance().AUTOINSERT_PAIR_BRACKET = originalPairBracket
            CodeInsightSettings.getInstance().SMART_INDENT_ON_ENTER = originalSmartIndent
        } finally {
            super.tearDown()
        }
    }

    fun testQuotePairIsOneUndoableEditBeforeAnotherArgument() {
        assertTypingRoundTrip("print(<caret>, 2)", '"', "print(\"<caret>\", 2)")
    }

    fun testBracketPairIsOneUndoableEdit() {
        assertTypingRoundTrip("local t = <caret>", '{', "local t = {<caret>}")
    }

    fun testEnterBeforeElseRestoresOriginalWhitespaceOnUndo() {
        assertTypingRoundTrip(
            "if ok then   <caret>else fallback() end",
            '\n',
            "if ok then\n    <caret>\nelse fallback() end",
        )
    }

    fun testEnterInsideWhitespaceBeforeElseRestoresOriginalCaretAndSpacesOnUndo() {
        assertTypingRoundTrip(
            "if ok then  <caret> else fallback() end",
            '\n',
            "if ok then\n    <caret>\nelse fallback() end",
        )
    }

    fun testEnterPreservesCommentBeforeCaretAndRestoresSpacingOnUndo() {
        assertTypingRoundTrip(
            "if ok then --[[keep]]  <caret> else fallback() end",
            '\n',
            "if ok then --[[keep]]\n    <caret>\nelse fallback() end",
        )
    }

    fun testEnterPreservesStatementBeforeCaretAndRestoresSpacingOnUndo() {
        assertTypingRoundTrip(
            "if ok then work()  <caret> else fallback() end",
            '\n',
            "if ok then work()\n    <caret>\nelse fallback() end",
        )
    }

    fun testBlockEnterDeclinesContentAfterCaretAndKeywordInteriors() {
        val enter = LuaEnterBetweenBlockDelimitersHandler(XMakeLanguage.INSTANCE)
        val sources = listOf(
            "if ok then  <caret> --[[keep]] else fallback() end",
            "if ok then  <caret> work() else fallback() end",
            "if ok then el<caret>se fallback() end",
        )
        for (source in sources) {
            val file = configureXMakeLua(source)
            val offset = Ref.create(myFixture.caretOffset)
            val advance = Ref.create(0)
            WriteCommandAction.runWriteCommandAction(project) {
                val result = enter.preprocessEnter(
                    file, myFixture.editor, offset, advance, DataContext.EMPTY_CONTEXT, null
                )
                assertEquals(source, EnterHandlerDelegate.Result.Continue, result)
            }
            assertEquals(source, source.indexOf(caret), offset.get())
            assertEquals(source, 0, advance.get())
            assertEditorState("delegate declined $source", source)
        }
    }

    fun testTypingExistingClosersAdvancesOneCharacterAtATime() {
        code { "print('x<caret>')" }.editor {
            type('\'')
            myFixture.checkResult("print('x'<caret>)")
            type(')')
            myFixture.checkResult("print('x')<caret>")
        }
    }

    fun testDisabledPairingInsertsOnlyTheTypedCharacter() {
        CodeInsightSettings.getInstance().AUTOINSERT_PAIR_QUOTE = false
        CodeInsightSettings.getInstance().AUTOINSERT_PAIR_BRACKET = false
        code { "print<caret>" }.editor {
            type('(')
            myFixture.checkResult("print(<caret>")
            type('"')
            myFixture.checkResult("print(\"<caret>")
        }
    }

    fun testRealQuoteInputAcrossALevelledCommentBoundary() {
        code { "--[=[ wrong ]] <caret> ]=]" }.editor {
            type('"')
            myFixture.checkResult("--[=[ wrong ]] \"<caret> ]=]")
        }
        code { "--[=[ wrong ]] ]=] local s = <caret>" }.editor {
            type('"')
            myFixture.checkResult("--[=[ wrong ]] ]=] local s = \"<caret>\"")
        }
    }

    private fun assertTypingRoundTrip(before: String, key: Char, after: String) {
        configureXMakeLua(before)
        val editor = TextEditorProvider.getInstance().getTextEditor(myFixture.editor)
        val undo = UndoManager.getInstance(project)
        myFixture.type(key)
        assertEditorState("typing", after)
        assertTrue(undo.isUndoAvailable(editor))
        undo.undo(editor)
        assertEditorState("undo", before)
        assertTrue(undo.isRedoAvailable(editor))
        undo.redo(editor)
        assertEditorState("redo", after)
    }

    private fun assertEditorState(step: String, expected: String) {
        val document = myFixture.editor.document
        PsiDocumentManager.getInstance(project).commitDocument(document)
        assertEquals(step, expected, document.text.replaceRange(myFixture.caretOffset, myFixture.caretOffset, caret))
        assertEquals(step, document.text, myFixture.file.text)
        myFixture.checkResult(expected)
    }

    fun testTypingQuoteInsideAnUnclosedLongBracketStringStillInsertsThePair() {
        code { "local s = [[ abc\"<caret>" }.editor {
            typeAfter('"')

            view()
                .documentIs("local s = [[ abc\"\"", trimActual = false)
                .caretAt("local s = [[ abc\"".length)
        }
    }

    /** A long bracket that closed holds no quote state: what follows it is code, and a
     *  quote there opens a string of its own. */
    fun testTypingQuoteAfterAClosedLongBracketStringWithQuotesInsideInsertsThePair() {
        code { "local s = [[ a\"b ]] \"<caret>" }.editor {
            typeAfter('"')

            view()
                .documentIs("local s = [[ a\"b ]] \"\"", trimActual = false)
                .caretAt("local s = [[ a\"b ]] \"".length)
        }
    }

    /** The same answer for a long comment that closed: the quotes it held were prose. */
    fun testTypingQuoteAfterAClosedLongCommentWithQuotesInsideInsertsThePair() {
        code { "--[[ c\"d ]] \"<caret>" }.editor {
            typeAfter('"')

            view()
                .documentIs("--[[ c\"d ]] \"\"", trimActual = false)
                .caretAt("--[[ c\"d ]] \"".length)
        }
    }

    fun testTypingQuoteInsideAnUnclosedLongCommentInsertsNoPair() {
        code { "--[[ c\"<caret>" }.editor {
            typeAfter('"')

            view().documentIs("--[[ c\"", trimActual = false)
        }
    }

    fun testTypingQuoteAfterALineCommentInsertsNoPair() {
        code { "-- hi\"<caret>" }.editor {
            typeAfter('"')

            view().documentIs("-- hi\"", trimActual = false)
        }
    }

    fun testTypingQuoteInsideAnOrdinaryStringInsertsNoPair() {
        code { "local s = \"abc'<caret>" }.editor {
            typeAfter('\'')

            view().documentIs("local s = \"abc'", trimActual = false)
        }
    }

    fun testTypingQuoteBeforeAnUnclosedLongBracketStringStillInsertsThePair() {
        code { "local s = [[ abc<caret>" }.editor {
            typeBefore('"')

            view()
                .documentIs("local s = [[ abc\"\"", trimActual = false)
                .caretAt("local s = [[ abc\"".length)
        }
    }

    fun testTypingQuoteInsideAnUnclosedLongCommentBeforeTextInsertsNoPair() {
        code { "--[[ c<caret> tail" }.editor {
            typeBefore('"')

            view().documentIs("--[[ c tail", trimActual = false)
        }
    }

    private fun typeAfter(char: Char) {
        WriteCommandAction.runWriteCommandAction(myFixture.project) {
            handler.charTyped(char, myFixture.project, myFixture.editor, myFixture.file)
        }
        PsiDocumentManager.getInstance(myFixture.project).commitDocument(myFixture.editor.document)
    }

    private fun typeBefore(char: Char) {
        WriteCommandAction.runWriteCommandAction(myFixture.project) {
            handler.beforeCharTyped(char, myFixture.project, myFixture.editor, myFixture.file, myFixture.file.fileType)
        }
        PsiDocumentManager.getInstance(myFixture.project).commitDocument(myFixture.editor.document)
    }
}
