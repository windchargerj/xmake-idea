package io.xmake.lang.lua.psi.shape

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import io.xmake.lang.lua.grammar.LuaParser
import io.xmake.lang.lua.psi.LuaExpression
import io.xmake.lang.lua.psi.LuaFieldList
import io.xmake.lang.lua.psi.LuaTableConstructor
import org.antlr.intellij.adaptor.lexer.RuleIElementType

object LuaStaticTableConstructors {
    fun table(element: PsiElement): LuaTableConstructor? =
        element.staticLuaTable()

    /** The exact strings of the positional fields of a table, in the order they are written, or
     *  null when the table does not parse, when one of them is anything else, or when a field is
     *  written with a key that is not a string. A string key is not positional. Any other key
     *  may be a number, which xmake's `table.join` inserts positionally in `pairs` order, a
     *  `pairs` order the Lua manual leaves undefined, and `[1] = ...` beside a positional item
     *  repeats the key, which the manual leaves undefined too (`core/base/table.lua`). */
    fun positionalStrings(table: LuaTableConstructor): List<String>? {
        if (PsiTreeUtil.findChildOfType(table, PsiErrorElement::class.java) != null) {
            return null
        }
        val fieldList = PsiTreeUtil.getChildOfType(table, LuaFieldList::class.java) ?: return emptyList()
        val strings = mutableListOf<String>()
        directFields(fieldList).forEach { field ->
            ProgressManager.checkCanceled()
            if (field.node.firstChildNode?.text == "[") {
                val key = field.children.filterIsInstance<LuaExpression>().firstOrNull() ?: return null
                if (LuaStaticStringLiterals.exactUnescapedStaticContentText(key) == null) return null
                return@forEach
            }
            if (field.children.any { child -> child.text == "=" }) return@forEach
            val value = field.children.filterIsInstance<LuaExpression>().singleOrNull() ?: return null
            strings += LuaStaticStringLiterals.exactUnescapedStaticContentText(value) ?: return null
        }
        return strings
    }

    private fun PsiElement.staticLuaTable(): LuaTableConstructor? =
        when (this) {
            is LuaTableConstructor -> this
            is LuaExpression -> PsiTreeUtil.findChildOfType(this, LuaTableConstructor::class.java)
                ?.takeIf { text.trim() == it.text }

            else -> null
        }

    private fun directFields(fieldList: LuaFieldList): List<PsiElement> =
        fieldList.children.filter { child ->
            (child.node.elementType as? RuleIElementType)?.ruleIndex == LuaParser.RULE_field
        }
}
