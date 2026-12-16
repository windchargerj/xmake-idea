package io.xmake.lang.lua.psi.shape

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.grammar.LuaParser
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFunctionDefinition
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.LuaTableConstructor
import org.antlr.intellij.adaptor.lexer.RuleIElementType
import org.antlr.intellij.adaptor.lexer.TokenIElementType

internal enum class LuaLiteralKind { STRING, NUMBER, BOOLEAN, NIL, TABLE, FUNCTION, INCOMPLETE, EXPRESSION }

/** Only the entire expression counts. A literal in a call, index or binary operand belongs to that child. */
internal fun PsiElement.literalKind(): LuaLiteralKind =
    when (val value = directValue()) {
        is LuaString -> when (value.firstChild?.tokenType) {
            LuaLexer.NORMALSTRING, LuaLexer.CHARSTRING, LuaLexer.LONGSTRING -> LuaLiteralKind.STRING
            else -> LuaLiteralKind.INCOMPLETE
        }
        is LuaTableConstructor -> LuaLiteralKind.TABLE
        is LuaFunctionDefinition -> LuaLiteralKind.FUNCTION
        is PsiErrorElement -> LuaLiteralKind.INCOMPLETE
        else -> when (value.tokenType) {
            LuaLexer.TRUE, LuaLexer.FALSE -> LuaLiteralKind.BOOLEAN
            LuaLexer.NIL -> LuaLiteralKind.NIL
            else -> if (value.numberMagnitude() != null) LuaLiteralKind.NUMBER else LuaLiteralKind.EXPRESSION
        }
    }

/** Argument sugar already supplies the value node. An expression can wrap it in grouping parentheses. */
internal fun PsiElement.directValue(): PsiElement {
    val value = unparenthesized()
    if (value !is LuaExpression) return value
    return value.firstChild?.takeIf { it == value.lastChild } ?: value
}

private val PsiElement.tokenType: Int? get() = (node.elementType as? TokenIElementType)?.antlrTokenType

/** The grammar puts the minus outside the number. Accept one sign, without evaluating its operand. */
private fun PsiElement.numberMagnitude(): PsiElement? {
    val number = if (this is LuaExpression && firstChild?.tokenType == LuaLexer.MINUS) {
        (lastChild as? LuaExpression)?.directValue() ?: return null
    } else this
    return number.takeIf { (it.node.elementType as? RuleIElementType)?.ruleIndex == LuaParser.RULE_number }
}

internal fun LuaExpression.numericLiteral(): Double? {
    val value = directValue()
    val number = value.numberMagnitude() ?: return null
    val magnitude = when (number.firstChild?.tokenType) {
        LuaLexer.HEX -> number.text.drop(2).toLongOrNull(16)?.toDouble()
        else -> number.text.toDoubleOrNull()
    } ?: return null
    return if (value == number) magnitude else -magnitude
}
