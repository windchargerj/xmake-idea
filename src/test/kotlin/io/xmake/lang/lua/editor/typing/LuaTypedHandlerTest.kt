package io.xmake.lang.lua.editor.typing

import com.intellij.codeInsight.CodeInsightSettings
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import io.xmake.lang.XMakeTestCase
import io.xmake.lang.xmake.language.XMakeLanguage

class LuaTypedHandlerTest : XMakeTestCase() {

    private var originalPairQuote = false
    private val handler = LuaTypedHandler(XMakeLanguage.INSTANCE)

    override fun setUp() {
        super.setUp()
        val settings = CodeInsightSettings.getInstance()
        originalPairQuote = settings.AUTOINSERT_PAIR_QUOTE
        settings.AUTOINSERT_PAIR_QUOTE = true
    }

    override fun tearDown() {
        try {
            CodeInsightSettings.getInstance().AUTOINSERT_PAIR_QUOTE = originalPairQuote
        } finally {
            super.tearDown()
        }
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
