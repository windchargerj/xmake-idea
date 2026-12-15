package io.xmake.lang.lua.text

internal object LuaStringTextScanner {

    fun isInsideUnclosedShortStringOnCurrentLine(
        text: CharSequence,
        lineStartOffset: Int,
        caretOffset: Int,
        checkCanceled: () -> Unit = {}
    ): Boolean {
        var quote: Char? = null
        var index = lineStartOffset.coerceAtLeast(0)
        val endOffset = caretOffset.coerceIn(0, text.length)
        while (index < endOffset) {
            checkCanceled()
            val current = text[index]
            if (quote != null) {
                if (current == quote && !LuaLexicalPrimitives.isEscaped(text, index)) {
                    quote = null
                }
                index++
                continue
            }

            when {
                current == '"' || current == '\'' -> {
                    quote = current
                    index++
                }

                current == '[' -> {
                    index = LuaLongBracketTextScanner.skipLongBracket(text, index, checkCanceled) ?: (index + 1)
                }

                LuaLexicalPrimitives.isLineCommentStart(text, index) -> {
                    index = LuaLongBracketTextScanner.skipLongComment(text, index, checkCanceled)
                        ?: LuaLexicalPrimitives.indexOfNextLine(text, index + 2, checkCanceled)
                }

                else -> index++
            }
        }
        return quote != null
    }

    fun isInsideLongBracketString(
        text: String,
        caretOffset: Int,
        checkCanceled: () -> Unit = {}
    ): Boolean = LuaLongBracketTextScanner.isInsideLongBracket(
        text = text,
        caretOffset = caretOffset,
        checkCanceled = checkCanceled,
        onUnclosedLongComment = { false }
    ) { closerStart -> closerStart == null || caretOffset <= closerStart }

    fun skipQuotedString(
        text: CharSequence,
        startIndex: Int,
        checkCanceled: () -> Unit = {}
    ): Int {
        val quote = text[startIndex]
        var index = startIndex + 1
        while (index < text.length) {
            checkCanceled()
            if (text[index] == quote && !LuaLexicalPrimitives.isEscaped(text, index)) {
                return index + 1
            }
            index++
        }
        return text.length
    }
}
