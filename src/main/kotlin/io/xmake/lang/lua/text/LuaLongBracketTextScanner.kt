package io.xmake.lang.lua.text

internal object LuaLongBracketTextScanner {

    private data class LongBracket(
        val equalsCount: Int,
        val contentStartOffset: Int
    ) {
        val closerLength: Int
            get() = equalsCount + 2
    }

    fun skipLongBracket(
        text: CharSequence,
        startIndex: Int,
        checkCanceled: () -> Unit = {}
    ): Int? {
        val bracket = parseLongBracketOpener(text, startIndex, checkCanceled) ?: return null
        val closerStart = findLongBracketCloser(text, bracket, checkCanceled) ?: return text.length
        return closerStart + bracket.closerLength
    }

    fun skipLongComment(
        text: CharSequence,
        startIndex: Int,
        checkCanceled: () -> Unit = {}
    ): Int? {
        val bracket = parseLongCommentOpener(text, startIndex, checkCanceled) ?: return null
        val closerStart = findLongBracketCloser(text, bracket, checkCanceled) ?: return text.length
        return closerStart + bracket.closerLength
    }

    /** A missing closer is reported as null. The caller decides whether strings or comments count. */
    fun isInsideLongBracket(
        text: CharSequence,
        caretOffset: Int,
        checkCanceled: () -> Unit = {},
        onUnclosedLongComment: () -> Boolean,
        insideLongString: (closerStart: Int?) -> Boolean
    ): Boolean {
        if (caretOffset <= 0 || caretOffset > text.length) return false

        var index = 0
        while (index < caretOffset) {
            checkCanceled()
            val current = text[index]
            when {
                current == '"' || current == '\'' -> {
                    index = LuaStringTextScanner.skipQuotedString(text, index, checkCanceled)
                }

                current == '[' -> {
                    val bracket = parseLongBracketOpener(text, index, checkCanceled)
                    if (bracket == null) {
                        index++
                        continue
                    }
                    val closer = findLongBracketCloser(text, bracket, checkCanceled)
                    if (insideLongString(closer)) return true
                    if (closer == null) return false
                    index = closer + bracket.closerLength
                }

                LuaLexicalPrimitives.isLineCommentStart(text, index) -> {
                    val comment = parseLongCommentOpener(text, index, checkCanceled)
                    if (comment == null) {
                        index = LuaLexicalPrimitives.indexOfNextLine(text, index + 2, checkCanceled)
                        continue
                    }
                    val closer = findLongBracketCloser(text, comment, checkCanceled)
                    if (closer == null || caretOffset <= closer) return onUnclosedLongComment()
                    index = closer + comment.closerLength
                }

                else -> index++
            }
        }
        return false
    }

    private fun parseLongCommentOpener(
        text: CharSequence,
        startIndex: Int,
        checkCanceled: () -> Unit = {}
    ): LongBracket? {
        if (!LuaLexicalPrimitives.isLineCommentStart(text, startIndex)) {
            return null
        }
        return parseLongBracketOpener(text, startIndex + 2, checkCanceled)
    }

    private fun parseLongBracketOpener(
        text: CharSequence,
        startIndex: Int,
        checkCanceled: () -> Unit = {}
    ): LongBracket? {
        if (startIndex >= text.length || text[startIndex] != '[') {
            return null
        }

        var index = startIndex + 1
        while (index < text.length && text[index] == '=') {
            checkCanceled()
            index++
        }
        if (index >= text.length || text[index] != '[') {
            return null
        }
        return LongBracket(
            equalsCount = index - startIndex - 1,
            contentStartOffset = index + 1
        )
    }

    private fun findLongBracketCloser(
        text: CharSequence,
        bracket: LongBracket,
        checkCanceled: () -> Unit = {}
    ): Int? {
        var index = bracket.contentStartOffset
        while (index < text.length) {
            checkCanceled()
            if (text[index] == ']' && matchesLongBracketCloser(text, index, bracket.equalsCount)) {
                return index
            }
            index++
        }
        return null
    }

    private fun matchesLongBracketCloser(text: CharSequence, startIndex: Int, equalsCount: Int): Boolean {
        if (startIndex + equalsCount + 1 >= text.length || text[startIndex] != ']') {
            return false
        }
        var index = startIndex + 1
        repeat(equalsCount) {
            if (text[index] != '=') {
                return false
            }
            index++
        }
        return text[index] == ']'
    }
}
