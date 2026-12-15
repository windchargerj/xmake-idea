package io.xmake.lang.lua.psi.shape

import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaString
import org.antlr.intellij.adaptor.lexer.TokenIElementType

object LuaStaticStringLiterals {
    fun rawText(element: PsiElement): String? =
        element.staticLuaString()?.text

    fun contentText(element: PsiElement): String? =
        rawText(element)
            ?.takeIf { it.length >= 2 }
            ?.let { raw ->
                raw.unquoteShortString()
                    .takeIf { raw.isShortString() }
                    ?: raw.exactLongBracketContentText()
                    ?: raw
            }

    fun exactUnescapedStaticContentText(element: PsiElement): String? =
        rawText(element)?.let { raw ->
            raw.unescapedShortStringContent() ?: raw.exactLongBracketContentText()
        }

    /**
     * The raw-text range holding [exactUnescapedStaticContentText] — skipping the
     * quoting/bracket delimiters and a long-bracket first newline — so consumers
     * (reference ranges, highlight spans) agree with the canonical content text.
     */
    fun exactUnescapedStaticContentRange(element: PsiElement): TextRange? =
        rawText(element)?.let { raw ->
            exactShortStringContentRange(raw) ?: exactLongBracketContentRange(raw)
        }

    /**
     * The content range of [string] in file coordinates. The delimiters and a
     * long-bracket first newline are skipped; an unterminated token contributes
     * everything up to its end, so the text being typed is never cut short.
     */
    fun contentRange(string: LuaString): TextRange? {
        val raw = string.text
        val content = when ((string.firstChild?.node?.elementType as? TokenIElementType)?.antlrTokenType) {
            LuaLexer.NORMALSTRING, LuaLexer.CHARSTRING -> TextRange(1, raw.length - 1)
            LuaLexer.UNTERMINATED_NORMALSTRING, LuaLexer.UNTERMINATED_CHARSTRING -> TextRange(1, raw.length)
            LuaLexer.LONGSTRING, LuaLexer.UNTERMINATED_LONGSTRING ->
                longBracket(raw)?.let { TextRange(it.contentStart, it.contentEnd(raw)) }
            else -> null
        } ?: return null
        return content.shiftRight(string.textRange.startOffset)
    }

    private fun PsiElement.staticLuaString(): LuaString? =
        when (this) {
            is LuaString -> this
            is LuaExpression -> PsiTreeUtil.findChildOfType(this, LuaString::class.java)
                ?.takeIf { text.trim() == it.text }

            else -> null
        }

    private fun String.unquoteShortString(): String =
        when {
            length >= 2 && startsWith("'") && endsWith("'") -> substring(1, length - 1)
            length >= 2 && startsWith("\"") && endsWith("\"") -> substring(1, length - 1)
            else -> this
        }

    private fun String.isShortString(): Boolean =
        (startsWith("'") && endsWith("'")) || (startsWith("\"") && endsWith("\""))

    private fun String.unescapedShortStringContent(): String? {
        if (length < 2) {
            return null
        }
        val quote = first()
        if ((quote != '\'' && quote != '"') || last() != quote) {
            return null
        }
        val content = substring(1, lastIndex)
        return content.takeUnless { '\\' in it }
    }

    private fun exactShortStringContentRange(raw: String): TextRange? =
        raw.unescapedShortStringContent()?.let { TextRange(1, raw.length - 1) }

    private class LongBracket(val contentStart: Int, private val closer: String) {

        /** Before the closer, or the token end while the closer is still missing. */
        fun contentEnd(raw: String): Int =
            if (raw.endsWith(closer) && raw.length - closer.length >= contentStart) {
                raw.length - closer.length
            } else {
                raw.length
            }
    }

    private fun longBracket(raw: String): LongBracket? {
        if (raw.isEmpty() || raw.first() != '[') return null
        var openerEnd = 1
        while (openerEnd < raw.length && raw[openerEnd] == '=') {
            openerEnd++
        }
        if (openerEnd >= raw.length || raw[openerEnd] != '[') return null

        var contentStart = openerEnd + 1
        if (contentStart < raw.length && raw[contentStart].isLuaNewline()) {
            val nextIndex = contentStart + 1
            if (nextIndex < raw.length &&
                raw[nextIndex].isLuaNewline() &&
                raw[nextIndex] != raw[contentStart]
            ) {
                contentStart = nextIndex + 1
            } else {
                contentStart++
            }
        }
        return LongBracket(contentStart, "]" + "=".repeat(openerEnd - 1) + "]")
    }

    private fun exactLongBracketContentRange(raw: String): TextRange? {
        val bracket = longBracket(raw) ?: return null
        val contentEnd = bracket.contentEnd(raw)
        return TextRange(bracket.contentStart, contentEnd).takeUnless { contentEnd == raw.length }
    }

    private fun String.exactLongBracketContentText(): String? =
        exactLongBracketContentRange(this)?.let { substring(it.startOffset, it.endOffset) }

    private fun Char.isLuaNewline(): Boolean = this == '\n' || this == '\r'
}
