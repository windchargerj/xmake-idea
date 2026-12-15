package io.xmake.lang.lua.text

internal object LuaCommentTextScanner {

    fun isInSingleLineComment(textBeforeCaret: String): Boolean =
        isInSingleLineComment(textBeforeCaret, textBeforeCaret.length)

    /** Whether the caret at [caretOffset] sits in a line comment: quotes, long strings and long
     *  comments are skipped as whole tokens, so a `--` inside one of them is not a comment. */
    fun isInSingleLineComment(text: String, caretOffset: Int): Boolean {
        val end = caretOffset.coerceIn(0, text.length)
        var lineComment = false
        var index = 0
        while (index < end) {
            val current = text[index]
            if (lineComment) {
                if (current == '\n' || current == '\r') {
                    lineComment = false
                }
                index++
                continue
            }
            when {
                current == '"' || current == '\'' -> index = skipShortString(text, index, end)
                current == '[' -> index = LuaLongBracketTextScanner.skipLongBracket(text, index) ?: (index + 1)
                LuaLexicalPrimitives.isLineCommentStart(text, index) -> {
                    val longCommentEnd = LuaLongBracketTextScanner.skipLongComment(text, index)
                    if (longCommentEnd != null) {
                        index = longCommentEnd
                    } else {
                        lineComment = true
                        index += 2
                    }
                }
                else -> index++
            }
        }
        return lineComment
    }

    private fun skipShortString(text: String, start: Int, end: Int): Int {
        val quote = text[start]
        var index = start + 1
        while (index < end) {
            val current = text[index]
            if (current == '\\') {
                index += 2
                continue
            }
            if (current == quote) return index + 1
            if (current == '\n' || current == '\r') return index
            index++
        }
        return end
    }

    fun isInsideBlockComment(text: String, caretOffset: Int): Boolean =
        isInsideBlockComment(text, caretOffset) {}

    fun isInsideBlockComment(
        text: String,
        caretOffset: Int,
        checkCanceled: () -> Unit
    ): Boolean = LuaLongBracketTextScanner.isInsideLongBracket(
        text = text,
        caretOffset = caretOffset,
        checkCanceled = checkCanceled,
        onUnclosedLongComment = { true }
    ) { false }
}
