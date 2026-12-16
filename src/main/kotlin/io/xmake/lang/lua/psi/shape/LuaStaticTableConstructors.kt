package io.xmake.lang.lua.psi.shape

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.grammar.LuaParser
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFieldList
import io.xmake.lang.lua.psi.LuaString
import io.xmake.lang.lua.psi.LuaTableConstructor
import org.antlr.intellij.adaptor.lexer.RuleIElementType

object LuaStaticTableConstructors {
    fun table(element: PsiElement): LuaTableConstructor? = element.directValue() as? LuaTableConstructor

    /** Exact positional strings in source order, or null if the contents or order are uncertain. */
    fun positionalStrings(table: LuaTableConstructor): List<String>? =
        positionalStringExpressions(table)?.map { string ->
            requireNotNull(LuaStaticStringLiterals.exactUnescapedStaticContentText(string))
        }

    fun positionalStringExpressions(table: LuaTableConstructor): List<LuaString>? {
        if (PsiTreeUtil.findChildOfType(table, PsiErrorElement::class.java) != null) return null
        val strings = mutableListOf<LuaString>()
        for (field in table.directFields()) {
            ProgressManager.checkCanceled()
            // table.join collects numeric keys in unspecified pairs order. Only proven string keys are safe to skip.
            if (field.text.trimStart().startsWith("[")) {
                val key = field.children.filterIsInstance<LuaExpression>().firstOrNull() ?: return null
                if (exactStaticString(key) == null) return null
                continue
            }
            if (field.children.any { it.text == "=" }) continue

            val value = field.children.filterIsInstance<LuaExpression>().singleOrNull() ?: return null
            strings += exactStaticString(value) ?: return null
        }
        return strings
    }

    /** The first positional field and explicit `[1]` fields can all write the same slot.
     * Lua leaves their write order unspecified, so all writes must agree. */
    internal fun firstIndexShape(table: LuaTableConstructor): LuaFirstIndexShape {
        if (PsiTreeUtil.findChildOfType(table, PsiErrorElement::class.java) != null || table.lastChild?.text != "}") {
            return LuaFirstIndexShape.UNKNOWN
        }
        var seenPositional = false
        var firstIndex: LuaFirstIndexShape? = null
        for (field in table.directFields()) {
            ProgressManager.checkCanceled()
            val expressions = field.children.filterIsInstance<LuaExpression>()
            val first = field.firstChild
            when {
                first is LuaExpression -> {
                    if (seenPositional) continue
                    seenPositional = true
                }
                first?.text == "[" -> {
                    val key = expressions.firstOrNull() ?: return LuaFirstIndexShape.UNKNOWN
                    val kind = key.literalKind()
                    if (kind == LuaLiteralKind.STRING || kind == LuaLiteralKind.BOOLEAN) continue
                    val index = key.numericLiteral() ?: return LuaFirstIndexShape.UNKNOWN
                    if (index != 1.0) continue
                }
                else -> continue // name = value
            }

            val shape = expressions.lastOrNull()?.valueShape() ?: return LuaFirstIndexShape.UNKNOWN
            if (firstIndex != null && firstIndex != shape) return LuaFirstIndexShape.UNKNOWN
            firstIndex = shape
        }
        return firstIndex ?: LuaFirstIndexShape.NIL
    }

    private fun LuaExpression.valueShape(): LuaFirstIndexShape = when (literalKind()) {
        LuaLiteralKind.NIL -> LuaFirstIndexShape.NIL
        LuaLiteralKind.INCOMPLETE, LuaLiteralKind.EXPRESSION -> LuaFirstIndexShape.UNKNOWN
        else -> LuaFirstIndexShape.NON_NIL
    }

    private fun exactStaticString(element: LuaExpression): LuaString? =
        element.children.filterIsInstance<LuaString>().singleOrNull()
            ?.takeIf { string -> element.text.trim() == string.text }
            ?.takeIf { LuaStaticStringLiterals.exactUnescapedStaticContentText(it) != null }
}

internal fun LuaTableConstructor.directFields(): List<PsiElement> {
    val list = PsiTreeUtil.getChildOfType(this, LuaFieldList::class.java) ?: return emptyList()
    return list.children.filter { (it.node.elementType as? RuleIElementType)?.ruleIndex == LuaParser.RULE_field }
}

internal enum class LuaFirstIndexShape { NIL, NON_NIL, UNKNOWN }
