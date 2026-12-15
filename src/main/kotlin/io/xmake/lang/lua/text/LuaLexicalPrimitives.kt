package io.xmake.lang.lua.text

internal object LuaLexicalPrimitives {

    fun isEscaped(text: CharSequence, index: Int): Boolean {
        if (index <= 0 || index > text.lastIndex) {
            return false
        }

        var slashCount = 0
        var cursor = index - 1
        while (cursor >= 0 && text[cursor] == '\\') {
            slashCount++
            cursor--
        }
        return slashCount % 2 == 1
    }

    fun indexOfNextLine(
        text: CharSequence,
        startIndex: Int,
        checkCanceled: () -> Unit = {}
    ): Int {
        var index = startIndex
        while (index < text.length) {
            checkCanceled()
            if (text[index] == '\n' || text[index] == '\r') {
                return index + 1
            }
            index++
        }
        return text.length
    }

    fun isLineCommentStart(text: CharSequence, index: Int): Boolean =
        text[index] == '-' && index + 1 < text.length && text[index + 1] == '-'

    fun isIdentifierPart(char: Char): Boolean =
        char == '_' || char.isLetterOrDigit()
}
