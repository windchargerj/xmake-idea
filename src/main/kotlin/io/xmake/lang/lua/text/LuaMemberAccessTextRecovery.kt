package io.xmake.lang.lua.text

internal object LuaMemberAccessTextRecovery {

    data class MemberAccess(
        val receiverPath: String,
        val separator: Char,
        val receiverStartOffset: Int,
        val receiverEndOffset: Int
    )

    data class MemberAccessSyntax(
        val separator: Char,
        val separatorOffset: Int
    )

    fun detectMemberAccess(text: String, caretOffset: Int): MemberAccess? {
        // Heuristic boundary: this is a lexical recovery path for incomplete editor text, not Lua parsing.
        val memberAccessSyntax = detectMemberAccessSyntax(text, caretOffset) ?: return null
        val separatorIndex = memberAccessSyntax.separatorOffset
        val separator = memberAccessSyntax.separator

        var start = separatorIndex - 1
        while (start >= 0 && isMemberAccessReceiverPart(text[start])) {
            start--
        }

        val receiver = text.substring(start + 1, separatorIndex)
        return receiver.ifEmpty { null }?.let {
            MemberAccess(
                receiverPath = it,
                separator = separator,
                receiverStartOffset = start + 1,
                receiverEndOffset = separatorIndex
            )
        }
    }

    fun detectMemberAccessSyntax(text: String, caretOffset: Int): MemberAccessSyntax? {
        val separatorIndex = findMemberAccessSeparatorIndex(text, caretOffset) ?: return null
        return MemberAccessSyntax(
            separator = text[separatorIndex],
            separatorOffset = separatorIndex
        )
    }

    private fun findMemberAccessSeparatorIndex(text: String, caretOffset: Int): Int? {
        if (caretOffset <= 0 || caretOffset > text.length) {
            return null
        }

        var separatorIndex = caretOffset - 1
        while (separatorIndex >= 0 && LuaLexicalPrimitives.isIdentifierPart(text[separatorIndex])) {
            separatorIndex--
        }

        if (separatorIndex < 0) {
            return null
        }

        val separator = text[separatorIndex]
        if (separator != '.' && separator != ':') {
            return null
        }
        if (separator == '.' && text.hasNeighbor(separatorIndex, '.')) {
            return null
        }
        if (separator == ':' && text.hasNeighbor(separatorIndex, ':')) {
            return null
        }
        return separatorIndex
    }

    private fun String.hasNeighbor(index: Int, char: Char): Boolean =
        (index > 0 && this[index - 1] == char) ||
            (index + 1 < length && this[index + 1] == char)

    private fun isMemberAccessReceiverPart(char: Char): Boolean =
        LuaLexicalPrimitives.isIdentifierPart(char) || char == '.' || char == ':'
}
