package io.xmake.lang.lua.editor.typing

import com.intellij.codeInsight.AutoPopupController
import com.intellij.codeInsight.CodeInsightSettings
import com.intellij.codeInsight.editorActions.TypedHandlerDelegate
import com.intellij.lang.Language
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiFile
import io.xmake.lang.lua.text.LuaCommentTextScanner
import io.xmake.lang.lua.text.LuaLexicalPrimitives
import io.xmake.lang.lua.text.LuaMemberAccessTextRecovery
import io.xmake.lang.lua.text.LuaStringTextScanner

private val OPENING_BRACKETS = linkedMapOf(
    '(' to ')',
    '[' to ']',
    '{' to '}',
)

private val CLOSING_BRACKETS = OPENING_BRACKETS.values.toSet()

private val QUOTES = setOf('"', '\'')

private val PAIR_BOUNDARY_CHARS = setOf(
    ')', ']', '}', ',', ';', ':', '\n', '\r'
)

class LuaTypedHandler(private val language: Language) : TypedHandlerDelegate() {

    override fun beforeCharTyped(
        c: Char,
        project: Project,
        editor: Editor,
        file: PsiFile,
        fileType: FileType
    ): Result {
        if (!isTargetFile(file)) {
            return Result.CONTINUE
        }

        val settings = CodeInsightSettings.getInstance()
        val offset = editor.caretModel.offset
        val chars = editor.document.charsSequence

        if (c in CLOSING_BRACKETS &&
            settings.AUTOINSERT_PAIR_BRACKET &&
            offset < chars.length &&
            chars[offset] == c
        ) {
            editor.caretModel.moveToOffset(offset + 1)
            return Result.STOP
        }

        if (c in QUOTES && settings.AUTOINSERT_PAIR_QUOTE) {
            if (offset < chars.length &&
                chars[offset] == c &&
                !LuaLexicalPrimitives.isEscaped(chars, offset)
            ) {
                editor.caretModel.moveToOffset(offset + 1)
                return Result.STOP
            }

            if (shouldInsertPairBeforeTyping(chars, offset, c)) {
                editor.document.insertString(offset, "$c$c")
                editor.caretModel.moveToOffset(offset + 1)
                return Result.STOP
            }
        }

        return Result.CONTINUE
    }

    override fun charTyped(
        c: Char,
        project: Project,
        editor: Editor,
        file: PsiFile
    ): Result {
        if (!isTargetFile(file)) {
            return Result.CONTINUE
        }

        val settings = CodeInsightSettings.getInstance()
        val offset = editor.caretModel.offset
        val document = editor.document
        val text = document.charsSequence
        // `name:` being typed opens the members of the instance. A dot needs no request here:
        // the platform opens the lookup for it itself. A receiver that starts with a digit is a number.
        if (c == ':') {
            val receiver = LuaMemberAccessTextRecovery.detectMemberAccess(text.toString(), offset)?.receiverPath
            if (receiver != null && Character.isJavaIdentifierStart(receiver.first())) {
                AutoPopupController.getInstance(project).scheduleAutoPopup(editor)
            }
        }

        val closing = when (c) {
            in OPENING_BRACKETS -> if (settings.AUTOINSERT_PAIR_BRACKET) OPENING_BRACKETS.getValue(c) else return Result.CONTINUE
            in QUOTES -> if (settings.AUTOINSERT_PAIR_QUOTE) c else return Result.CONTINUE
            else -> return Result.CONTINUE
        }

        if (text.getOrNull(offset) == closing || !shouldInsertPairAfterTyping(text, offset, c)) {
            return Result.CONTINUE
        }

        document.insertString(offset, closing.toString())
        return Result.STOP
    }

    private fun shouldInsertPairAfterTyping(text: CharSequence, offset: Int, typedChar: Char): Boolean =
        shouldInsertPair(text, offset, typedChar, quoteOffset = offset - 1)

    private fun shouldInsertPairBeforeTyping(text: CharSequence, offset: Int, typedChar: Char): Boolean =
        shouldInsertPair(text, offset, typedChar, quoteOffset = offset)

    /** One answer for a pair around the caret: no comment on the line before it, the quote
     *  neither escaped nor inside another string, and the next character leaves the pair
     *  room. [quoteOffset] is where the quote sits once typed, where it is about to go
     *  before. The quote state is the scanner's, the one completion reads too. */
    private fun shouldInsertPair(text: CharSequence, offset: Int, typedChar: Char, quoteOffset: Int): Boolean {
        if (quoteOffset < 0 || offset > text.length) {
            return false
        }

        val textString = text.toString()
        if (LuaCommentTextScanner.isInSingleLineComment(textString, offset) ||
            LuaCommentTextScanner.isInsideBlockComment(textString, offset)
        ) {
            return false
        }

        if (typedChar in QUOTES &&
            (LuaLexicalPrimitives.isEscaped(text, quoteOffset) ||
                LuaStringTextScanner.isInsideUnclosedShortStringOnCurrentLine(
                    text,
                    lineStartOffset(textString, quoteOffset),
                    quoteOffset
                ))
        ) {
            return false
        }

        val nextChar = text.getOrNull(offset)
        return nextChar == null || nextChar.isWhitespace() || nextChar in PAIR_BOUNDARY_CHARS
    }

    private fun lineStartOffset(text: String, offset: Int): Int {
        var index = (offset - 1).coerceAtLeast(0)
        while (index > 0 && text[index - 1] != '\n' && text[index - 1] != '\r') {
            index--
        }
        return index
    }

    private fun isTargetFile(file: PsiFile): Boolean =
        file.language.isKindOf(language)
}
