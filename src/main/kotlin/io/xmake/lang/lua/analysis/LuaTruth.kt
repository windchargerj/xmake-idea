package io.xmake.lang.lua.analysis

import com.intellij.psi.PsiElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.analysis.LuaLiteralBranches.Verdict
import io.xmake.lang.lua.grammar.LuaLexer
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.shape.LuaLiteralKind
import io.xmake.lang.lua.psi.shape.directValue
import io.xmake.lang.lua.psi.shape.literalKind
import io.xmake.lang.lua.psi.shape.unparenthesized
import org.antlr.intellij.adaptor.lexer.TokenIElementType

/** Only false and nil are falsy. Null means that the result depends on a runtime value. */
internal fun PsiElement.literalTruth(): Boolean? = when (literalKind()) {
    LuaLiteralKind.NIL -> false
    LuaLiteralKind.BOOLEAN -> directValue().token == LuaLexer.TRUE
    LuaLiteralKind.NUMBER, LuaLiteralKind.STRING, LuaLiteralKind.TABLE, LuaLiteralKind.FUNCTION -> true
    LuaLiteralKind.INCOMPLETE -> null
    LuaLiteralKind.EXPRESSION -> (unparenthesized() as? LuaExpression)?.logicalTruth()
}

/** Lua returns one of the operands. Even an unknown left operand can give a known truth value. */
private fun LuaExpression.logicalTruth(): Boolean? {
    val first = firstChild ?: return null
    val right = lastChild as? LuaExpression ?: return null
    if (first.token == LuaLexer.NOT) return right.literalTruth()?.not()
    val left = first as? LuaExpression ?: return null
    val stopsOn = left.shortCircuitValue() ?: return null
    return when (left.literalTruth()) {
        stopsOn -> stopsOn
        null -> right.literalTruth()?.takeIf { it == stopsOn } // x and false, x or true
        else -> right.literalTruth()
    }
}

/** The left operand always runs. For the right operand it is the left value that decides. */
internal fun LuaExpression.operandEvaluation(): Verdict {
    val binary = parent as? LuaExpression ?: return Verdict.ALWAYS
    val left = binary.firstChild as? LuaExpression ?: return Verdict.ALWAYS
    if (this == left) return Verdict.ALWAYS
    val stopsOn = left.shortCircuitValue() ?: return Verdict.ALWAYS
    return when (left.literalTruth()) {
        stopsOn -> Verdict.NEVER
        null -> Verdict.MAYBE
        else -> Verdict.ALWAYS
    }
}

private fun LuaExpression.shortCircuitValue(): Boolean? =
    when (PsiTreeUtil.skipWhitespacesAndCommentsForward(this)?.token) {
        LuaLexer.AND -> false
        LuaLexer.OR -> true
        else -> null
    }

private val PsiElement.token: Int? get() = (node.elementType as? TokenIElementType)?.antlrTokenType
